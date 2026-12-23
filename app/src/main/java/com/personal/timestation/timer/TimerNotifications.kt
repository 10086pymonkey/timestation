package com.personal.timestation.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import com.personal.timestation.MainActivity
import com.personal.timestation.R
import com.personal.timestation.notify.TaskNotifications

/**
 * 计时通知。与任务提醒分两个通道（T10/T44）：
 * - 进行中通知：IMPORTANCE_DEFAULT 才会出现在正常区域（M0 实测 LOW 会被折叠），但设 setSilent 不响铃；
 * - 到时通知：单独通道，带声音与振动，只响一次。
 */
object TimerNotifications {

    const val CHANNEL_PROGRESS = "focus_progress"
    const val CHANNEL_DONE = "focus_done"
    const val NOTIFICATION_ID_PROGRESS = 4_210
    const val NOTIFICATION_ID_DONE = 4_211

    fun ensureChannels(context: Context) {
        val manager = manager(context) ?: return
        if (manager.getNotificationChannel(CHANNEL_PROGRESS) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_PROGRESS, "专注进行中", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "运行计时期间的常驻通知，不响铃"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        if (manager.getNotificationChannel(CHANNEL_DONE) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "专注结束", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "番茄到时或专注结束的提示"
                    enableVibration(true)
                }
            )
        }
    }

    fun progressText(elapsedMillis: Long, remainingMillis: Long?): String {
        val main = if (remainingMillis != null) {
            "剩余时间 ${formatDuration(remainingMillis)}"
        } else {
            "已专注 ${formatDuration(elapsedMillis)}"
        }
        return main
    }

    fun buildProgress(context: Context, state: FocusTimerState): Notification {
        ensureChannels(context)
        val title = state.taskTitle ?: "专注中"
        val remaining = state.remainingMillis
        return Notification.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_clock_small)
            .setContentTitle(title)
            .setContentText(progressText(state.elapsedMillis, remaining))
            .setShowWhen(false)
            .apply {
                if (state.phase == TimerPhase.RUNNING) {
                    // 把系统计时控件放进正文，由通知系统更新秒数。
                    val body = RemoteViews(context.packageName, R.layout.notification_focus_timer).apply {
                        setTextViewText(R.id.focus_notification_title, title)
                        setChronometer(
                            R.id.focus_notification_clock,
                            SystemClock.elapsedRealtime() + (remaining ?: -state.elapsedMillis),
                            if (remaining == null) "已专注 %s" else "剩余时间 %s",
                            true,
                        )
                        setChronometerCountDown(R.id.focus_notification_clock, remaining != null)
                    }
                    setCustomContentView(body)
                    setStyle(Notification.DecoratedCustomViewStyle())
                }
            }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSound(null)
            .setVibrate(null)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openApp(context))
            .build()
    }

    fun showProgress(context: Context, state: FocusTimerState) {
        if (!TaskNotifications.canPost(context)) return
        runCatching {
            manager(context)?.notify(NOTIFICATION_ID_PROGRESS, buildProgress(context, state))
        }
    }

    fun showDone(context: Context, title: String, text: String) {
        if (!TaskNotifications.canPost(context)) return
        ensureChannels(context)
        val notification = Notification.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_clock_small)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(openApp(context))
            .build()
        runCatching { manager(context)?.notify(NOTIFICATION_ID_DONE, notification) }
        cancelProgress(context)
    }

    fun cancelProgress(context: Context) {
        runCatching { manager(context)?.cancel(NOTIFICATION_ID_PROGRESS) }
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_FOCUS)
        }
        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_PROGRESS,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun formatDuration(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L) + 999) / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    private fun manager(context: Context): NotificationManager? =
        context.getSystemService(NotificationManager::class.java)
}
