package com.personal.timestation.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.personal.timestation.MainActivity
import com.personal.timestation.R

/**
 * 任务提醒通知。minSdk 30，直接用框架 API，不额外引入 support 库。
 *
 * 通道用 IMPORTANCE_DEFAULT：M0 真机实测 IMPORTANCE_LOW 会被系统折叠进"不重要通知"，
 * 用户下拉才看得到，等于没有提醒（T15）。
 */
object TaskNotifications {

    const val CHANNEL_REMINDER = "task_reminders"

    fun ensureChannel(context: Context) {
        val manager = manager(context) ?: return
        if (manager.getNotificationChannel(CHANNEL_REMINDER) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDER, "任务提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "到点提醒当天的任务"
                enableVibration(true)
                setShowBadge(true)
            }
        )
    }

    /** 系统级通知开关。API 30 没有运行时权限，新装应用默认关闭，必须看这个而不是只看权限（T14）。 */
    fun notificationsEnabled(context: Context): Boolean =
        manager(context)?.areNotificationsEnabled() ?: false

    fun post(context: Context, occurrenceId: String, title: String, body: String?, epochDay: Long) {
        ensureChannel(context)
        if (!notificationsEnabled(context)) return

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_EPOCH_DAY, epochDay)
            putExtra(MainActivity.EXTRA_OPEN_OCCURRENCE_ID, occurrenceId)
        }
        val pending = PendingIntent.getActivity(
            context,
            occurrenceId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val text = body?.takeIf { it.isNotBlank() } ?: "该开始这个任务了"
        val notification = Notification.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()

        runCatching {
            manager(context)?.notify(occurrenceId.hashCode(), notification)
        }
    }

    fun cancel(context: Context, occurrenceId: String) {
        manager(context)?.cancel(occurrenceId.hashCode())
    }

    private fun manager(context: Context): NotificationManager? =
        context.getSystemService(NotificationManager::class.java)

    /** API 33+ 需要运行时授权，低版本系统只要开关打开即可。 */
    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        return notificationsEnabled(context)
    }
}
