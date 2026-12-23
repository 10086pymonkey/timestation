package com.personal.timestation.timer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.personal.timestation.R
import com.personal.timestation.TimestationApp

/**
 * 计时前台服务：只负责「让进程活着 + 常驻通知」，计时逻辑全部在 [TimerController]。
 * 类型使用 specialUse 并如实填写用途（T07），不伪装成媒体播放或定位。
 */
class TimerService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as? TimestationApp)?.container
        val state = container?.timerController?.state?.value
        val notification = TimerNotifications.buildProgress(this, state ?: FocusTimerState())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                TimerNotifications.NOTIFICATION_ID_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(TimerNotifications.NOTIFICATION_ID_PROGRESS, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var running = false

        fun start(context: Context) {
            if (running) return
            val intent = Intent(context, TimerService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, TimerService::class.java)) }
            running = false
        }
    }
}
