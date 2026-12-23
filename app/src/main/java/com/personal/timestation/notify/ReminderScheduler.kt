package com.personal.timestation.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.personal.timestation.data.local.ReminderDao
import com.personal.timestation.data.local.ReminderEntity
import java.time.LocalDate
import java.time.ZoneId

/** 提醒能力现状，设置页据此给出可操作的提示。 */
data class ReminderStatus(
    val notificationAllowed: Boolean,
    val exactAlarmAllowed: Boolean,
    val scheduledCount: Int,
)

/**
 * 用 AlarmManager 排任务提醒。
 *
 * - 只登记未来 [WINDOW_DAYS] 天，避免一个每日任务就占用几十个闹钟；
 * - 每条通知触发后由 [ReminderReceiver] 接力登记该任务的下一条，形成滚动窗口；
 * - 找不到精确闹钟权限时退化为不精确闹钟，并在界面上明说可能延迟。
 */
class ReminderScheduler(
    private val context: Context,
    private val reminderDao: ReminderDao,
) {

    fun exactAlarmAllowed(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        return manager.canScheduleExactAlarms()
    }

    suspend fun rebuild(): ReminderStatus {
        val now = System.currentTimeMillis()
        // 清掉早已过期的提醒，避免表越积越大。
        reminderDao.deleteBefore(now - STALE_MILLIS)
        val windowEnd = now + WINDOW_DAYS * DAY_MILLIS
        val upcoming = reminderDao.between(now, windowEnd)
        upcoming.forEach { schedule(it) }
        return ReminderStatus(
            notificationAllowed = TaskNotifications.canPost(context),
            exactAlarmAllowed = exactAlarmAllowed(),
            scheduledCount = upcoming.size,
        )
    }

    /** 通知响过之后，为同一任务接力登记下一条（超出窗口也照登）。 */
    suspend fun scheduleNextFor(taskId: String) {
        val now = System.currentTimeMillis()
        val next = reminderDao.nextForTask(taskId, now + 60_000L) ?: return
        schedule(next)
    }

    fun schedule(reminder: ReminderEntity) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(reminder)
        val triggerAt = reminder.triggerAtEpochMillis
        runCatching {
            if (exactAlarmAllowed()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                // 没有精确闹钟权限时不假装精确：允许系统合并，最多可能晚几分钟。
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        }.onFailure { Log.w(TAG, "登记提醒失败 ${reminder.id}: ${it.message}") }
    }

    fun cancel(reminder: ReminderEntity) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        manager.cancel(pendingIntent(reminder))
    }

    /** 恢复备份前按 id 逐条取消旧登记；旧提醒行即将被替换，只余系统闹钟需要清。 */
    fun cancelById(reminderId: String) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE
            data = Uri.parse("timestation://reminder/$reminderId")
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminderId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.cancel(pending)
        // FLAG_UPDATE_CURRENT 下 cancel 不移除注册，用显式移除兜底（API 26+）。
        pending.cancel()
    }

    private fun pendingIntent(reminder: ReminderEntity): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE
            // data 参与 PendingIntent 的相等判断，保证不同提醒互不覆盖。
            data = Uri.parse("timestation://reminder/${reminder.id}")
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
        }
        return PendingIntent.getBroadcast(
            context,
            reminder.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "ReminderScheduler"
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val WINDOW_DAYS = 14
        private const val STALE_MILLIS = 2 * DAY_MILLIS

        fun triggerOf(epochDay: Long, minuteOfDay: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
            LocalDate.ofEpochDay(epochDay)
                .atStartOfDay(zone)
                .plusMinutes(minuteOfDay.toLong())
                .toInstant()
                .toEpochMilli()
    }
}
