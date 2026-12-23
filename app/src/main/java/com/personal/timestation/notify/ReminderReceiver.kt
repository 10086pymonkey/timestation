package com.personal.timestation.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.personal.timestation.TimestationApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 到点触发。触发时重新核对一遍数据库，而不是无条件弹通知：
 * 任务可能已被勾选、被删除，或提醒已被改时间 —— 这些情况下都不应该再响。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return
        val app = context.applicationContext as? TimestationApp ?: return
        val pending = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                deliver(app, reminderId)
            } catch (t: Throwable) {
                Log.w(TAG, "处理提醒失败: ${t.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun deliver(app: TimestationApp, reminderId: String) {
        val container = app.container
        val reminder = container.database.reminderDao().byId(reminderId) ?: return
        val occurrenceId = reminder.occurrenceId ?: return

        val now = System.currentTimeMillis()
        // 改时间后，旧广播可能已在队列里。以数据库里的最新时间为准。
        if (now < reminder.triggerAtEpochMillis) return
        // 迟到太久（例如关机数天）就不再补提醒，避免开机瞬间刷一排过期通知。
        if (now - reminder.triggerAtEpochMillis > ALLOW_LATE_MILLIS) return

        val occurrence = container.database.taskDao().occurrenceById(occurrenceId) ?: return
        if (occurrence.skipped || occurrence.deletedAtEpochMillis != null) return

        val completed = container.database.completionDao().activeFor(occurrenceId) != null
        if (completed) return

        val override = container.database.taskDao().overrideFor(occurrenceId)
        val version = container.database.taskDao().currentVersion(occurrence.taskId) ?: return
        val title = override?.title ?: version.title
        val body = override?.description ?: version.description

        TaskNotifications.post(
            context = app,
            occurrenceId = occurrenceId,
            title = title,
            body = body,
            epochDay = occurrence.scheduledEpochDay ?: occurrence.originEpochDay,
        )

        // 每天一条的滚动窗口：响过之后接力登记该任务的下一条。
        container.reminderScheduler.scheduleNextFor(occurrence.taskId)
    }

    companion object {
        const val ACTION_FIRE = "com.personal.timestation.action.FIRE_REMINDER"
        const val EXTRA_REMINDER_ID = "reminder_id"
        private const val TAG = "ReminderReceiver"
        private const val ALLOW_LATE_MILLIS = 3L * 60 * 60 * 1000
    }
}

/**
 * 重启与改时间后重建闹钟。AlarmManager 的登记在关机后不会保留，
 * 系统时间被改动后原来的绝对时间点也不再对应当天的提醒。
 */
class RescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val relevant = intent.action in setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
        )
        if (!relevant) return
        val app = context.applicationContext as? TimestationApp ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.container.syncAll()
            } catch (t: Throwable) {
                Log.w(TAG, "重建提醒失败: ${t.message}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "RescheduleReceiver"
    }
}
