package com.personal.timestation.ui.settings

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.timestation.data.backup.BackupManager
import com.personal.timestation.data.holiday.HolidayStatus
import com.personal.timestation.di.AppContainer
import com.personal.timestation.notify.TaskNotifications
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页里"能不能按时提醒"的现状。三项任何一项不满足，提醒都可能不准。 */
data class ReminderHealth(
    val notificationsEnabled: Boolean = false,
    val exactAlarmAllowed: Boolean = true,
    val ignoringBatteryOptimizations: Boolean = false,
)

data class SettingsUi(
    val health: ReminderHealth = ReminderHealth(),
    val holiday: HolidayStatus = HolidayStatus(emptyList(), null, emptyList()),
    val refreshing: Boolean = false,
    val message: String? = null,
    val backup: BackupUi = BackupUi(),
)

/** 备份与恢复的界面状态（M7）。 */
data class BackupUi(
    val busy: Boolean = false,
    val notice: Notice? = null,
    /** 预检通过、等待用户确认的恢复摘要；非空时弹确认框。 */
    val pendingRestoreSummary: BackupSummaryLite? = null,
) {
    data class Notice(val text: String, val isError: Boolean = false)

    /** 确认框里展示的文件摘要。 */
    data class BackupSummaryLite(
        val exportedAtEpochMillis: Long,
        val totalRows: Int,
        val schemaVersion: Int,
        val appVersion: String,
    )
}

class SettingsViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val _ui = MutableStateFlow(SettingsUi())
    val ui: StateFlow<SettingsUi> = _ui.asStateFlow()

    /** 恢复确认期间记住用户选的文件；VM 存活期内有效。 */
    private var pendingRestoreUri: Uri? = null

    fun refresh(appContext: Context) {
        viewModelScope.launch {
            val holiday = container.holidayRepository.status()
            _ui.value = _ui.value.copy(holiday = holiday)
        }
    }

    fun loadHealth(appContext: Context) {
        val alarmManager = appContext.getSystemService(AlarmManager::class.java)
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        _ui.value = _ui.value.copy(
            health = ReminderHealth(
                notificationsEnabled = TaskNotifications.canPost(appContext),
                exactAlarmAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    || alarmManager?.canScheduleExactAlarms() == true,
                ignoringBatteryOptimizations =
                    powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) == true,
            )
        )
        refresh(appContext)
    }

    /** 手动更新节假日数据。失败时保留已有缓存，并把原因写回界面。 */
    fun refreshHolidays(appContext: Context) {
        if (_ui.value.refreshing) return
        _ui.value = _ui.value.copy(refreshing = true, message = null)
        viewModelScope.launch {
            val error = container.holidayRepository.refresh()
            val status = container.holidayRepository.status()
            // 数据变了要重新展开与重排提醒。
            container.syncAll()
            _ui.value = _ui.value.copy(
                refreshing = false,
                holiday = status,
                message = error ?: "已更新到最新数据",
            )
        }
    }

    fun clearMessage() {
        _ui.value = _ui.value.copy(message = null)
    }

    // ------------------------------------------------- 备份与恢复（M7）

    /** 专注设置（M7-07：设置页统一入口）。保存后让计时器读回最新值。
     *  第二次改进 P10：休息时长设置已删除，休息节奏由自动循环规则固定。 */
    fun saveFocusSettings(motto: String, customMinutes: Int) {
        viewModelScope.launch {
            container.settingsRepository.setMotto(motto)
            container.settingsRepository.setCustomMinutes(customMinutes)
            container.timerController.restore()
        }
    }

    fun exportBackup(uri: Uri) {
        if (_ui.value.backup.busy) return
        _ui.value = _ui.value.copy(backup = _ui.value.backup.copy(busy = true, notice = null), message = null)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.backupManager.exportTo(uri) }.fold(
                onSuccess = { summary ->
                    _ui.value = _ui.value.copy(
                        backup = _ui.value.backup.copy(
                            busy = false,
                            notice = BackupUi.Notice("已导出备份：${summary.totalRows}条记录"),
                        ),
                    )
                },
                onFailure = { e ->
                    _ui.value = _ui.value.copy(
                        backup = _ui.value.backup.copy(busy = false),
                        message = "导出失败：${e.message ?: "未知错误"}（当前数据未受影响）",
                    )
                },
            )
        }
    }

    fun requestRestore(openPicker: () -> Unit) {
        if (_ui.value.backup.busy) return
        if (container.timerController.state.value.isInProgress) {
            showRestoreBlocked()
            return
        }
        _ui.value = _ui.value.copy(backup = _ui.value.backup.copy(notice = null))
        openPicker()
    }

    private fun showRestoreBlocked() {
        pendingRestoreUri = null
        _ui.value = _ui.value.copy(
            backup = BackupUi(notice = BackupUi.Notice("专注计时正在进行，不能恢复备份", isError = true)),
        )
    }

    /** 用户选了文件：先预检，通过则弹确认框（PRD 13：替换前明确说明）。 */
    fun precheckRestore(uri: Uri) {
        if (_ui.value.backup.busy) return
        pendingRestoreUri = null
        _ui.value = _ui.value.copy(backup = _ui.value.backup.copy(busy = true, notice = null), message = null)
        viewModelScope.launch {
            try {
                when (val outcome = withContext(Dispatchers.IO) { container.backupManager.precheck(uri) }) {
                    is BackupManager.RestoreOutcome.Ready -> {
                        pendingRestoreUri = uri
                        _ui.value = _ui.value.copy(
                            backup = BackupUi(
                                pendingRestoreSummary = BackupUi.BackupSummaryLite(
                                    exportedAtEpochMillis = outcome.summary.exportedAtEpochMillis,
                                    totalRows = outcome.summary.totalRows,
                                    schemaVersion = outcome.summary.schemaVersion,
                                    appVersion = outcome.summary.appVersion,
                                ),
                            ),
                        )
                    }
                    is BackupManager.RestoreOutcome.BlockedByActiveTimer -> showRestoreBlocked()
                    else -> showRestoreError()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showRestoreError()
            } finally {
                if (_ui.value.backup.busy) {
                    _ui.value = _ui.value.copy(backup = BackupUi())
                }
            }
        }
    }

    fun cancelRestore() {
        pendingRestoreUri = null
        _ui.value = _ui.value.copy(backup = _ui.value.backup.copy(pendingRestoreSummary = null))
    }

    /** 确认恢复。失败时 BackupManager 已回滚，这里只负责呈现结果。 */
    fun confirmRestore() {
        val uri = pendingRestoreUri ?: return
        if (_ui.value.backup.busy) return
        pendingRestoreUri = null
        _ui.value = _ui.value.copy(backup = BackupUi(busy = true), message = null)
        viewModelScope.launch {
            try {
                when (val outcome = container.restoreBackup(uri)) {
                    is BackupManager.RestoreOutcome.Success -> {
                        _ui.value = _ui.value.copy(
                            backup = BackupUi(
                                notice = BackupUi.Notice(
                                    "已恢复 ${outcome.summary.totalRows} 条记录（备份于 " +
                                        formatSyncTime(outcome.summary.exportedAtEpochMillis) + "）",
                                ),
                            ),
                        )
                        container.scheduleRestoreMaintenance()
                    }
                    is BackupManager.RestoreOutcome.BlockedByActiveTimer -> showRestoreBlocked()
                    is BackupManager.RestoreOutcome.Failed,
                    is BackupManager.RestoreOutcome.Rejected,
                    is BackupManager.RestoreOutcome.Ready -> showRestoreError()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showRestoreError()
            } finally {
                if (_ui.value.backup.busy) {
                    _ui.value = _ui.value.copy(backup = BackupUi())
                }
            }
        }
    }

    private fun showRestoreError() {
        _ui.value = _ui.value.copy(
            backup = BackupUi(notice = BackupUi.Notice("恢复失败，当前数据未被改动", isError = true)),
        )
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(container) as T
        }
    }
}

/** 打开系统里对应的设置页，不在应用内伪造开关。 */
object SettingsIntents {

    fun appNotificationSettings(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun exactAlarmSettings(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun batteryOptimizationSettings(context: Context): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}

val holidaySyncFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

fun formatSyncTime(epochMillis: Long?): String {
    if (epochMillis == null) return "尚未更新"
    return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(holidaySyncFormatter)
}
