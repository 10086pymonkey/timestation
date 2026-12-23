package com.personal.timestation.di

import android.content.Context
import android.net.Uri
import android.util.Log
import com.personal.timestation.data.holiday.HolidayRepository
import com.personal.timestation.data.local.AppDatabase
import com.personal.timestation.data.recurrence.RecurrenceMaterializer
import com.personal.timestation.data.recurrence.WorkdayCalendar
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.backup.BackupManager
import com.personal.timestation.data.repository.CheckInRepository
import com.personal.timestation.data.repository.ListOrderRepository
import com.personal.timestation.data.repository.SettingsRepository
import com.personal.timestation.data.repository.StatsRepository
import com.personal.timestation.data.repository.TaskRepository
import com.personal.timestation.notify.ReminderScheduler
import com.personal.timestation.notify.ReminderStatus
import com.personal.timestation.notify.TaskNotifications
import com.personal.timestation.timer.TimerController
import com.personal.timestation.timer.TimerNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 手写依赖容器。项目规模不需要引入 DI 框架，保持构建简单、可读。
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val maintenanceLock = Mutex()

    val database: AppDatabase = AppDatabase.build(appContext)

    val taskRepository = TaskRepository(
        database.taskDao(),
        database.completionDao(),
        database.tagDao(),
        database.reminderDao(),
    )

    val focusRepository = FocusRepository(database.focusDao(), database.taskDao())


    val listOrderRepository = ListOrderRepository(database.listOrderDao())

    val checkInRepository = CheckInRepository(database.checkInDao())

    val statsRepository = StatsRepository(
        focusRepository = focusRepository,
        taskDao = database.taskDao(),
        completionDao = database.completionDao(),
        tagDao = database.tagDao(),
    )

    val settingsRepository = SettingsRepository(database.settingsDao())

    val timerController = TimerController(
        context = appContext,
        database = database,
        focusDao = database.focusDao(),
        checkpointDao = database.timerCheckpointDao(),
        settingsRepository = settingsRepository,
    )

    val holidayRepository = HolidayRepository(appContext, database.holidayDao(), database.settingsDao())

    val reminderScheduler = ReminderScheduler(appContext, database.reminderDao())
    val backupManager = BackupManager(
        context = appContext,
        database = database,
        reminderScheduler = reminderScheduler,
        hasActiveTimer = { timerController.state.value.isInProgress },
    )


    val materializer = RecurrenceMaterializer(
        database = database,
        calendarProvider = { from, to -> holidayRepository.calendar(from, to) },
    )

    init {
        TaskNotifications.ensureChannel(appContext)
        TimerNotifications.ensureChannels(appContext)
    }

    /** 统一的工作日快照，月历与重复生成共用（AC-30）。 */
    suspend fun workdayCalendar(fromEpochDay: Long, toEpochDay: Long): WorkdayCalendar =
        holidayRepository.calendar(fromEpochDay, toEpochDay)

    /**
     * 一次完整同步：节假日数据 → 重复展开 → 提醒重建。
     * 启动、开机、改时间、任务增删改之后都走这里，避免出现"只更新了一半"的状态。
     */
    suspend fun syncAll(): ReminderStatus {
        holidayRepository.bootstrap()
        return maintenanceLock.withLock {
            materializer.ensure()
            reminderScheduler.rebuild()
        }
    }

    suspend fun restoreBackup(uri: Uri): BackupManager.RestoreOutcome = withContext(Dispatchers.IO) {
        maintenanceLock.withLock { backupManager.restore(uri) }
    }

    /** 数据已经恢复，节假日联网和补齐实例可以独立完成。 */
    fun scheduleRestoreMaintenance() {
        maintenanceScope.launch {
            try {
                syncAll()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("AppContainer", "恢复后的任务和提醒同步失败", error)
            }
        }
    }
}
