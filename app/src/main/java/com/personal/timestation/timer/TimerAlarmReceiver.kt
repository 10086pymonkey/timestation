package com.personal.timestation.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.personal.timestation.TimestationApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 倒计时到点。进程被系统回收后闹钟会把应用拉起，这里按检查点结算并截断到目标时刻。 */
class TimerAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? TimestationApp ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.container.timerController.onTargetAlarm()
            } catch (t: Throwable) {
                Log.w(TAG, "结算到点计时失败: ${t.message}")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "TimerAlarmReceiver"
    }
}
