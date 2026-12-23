package com.personal.timestation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.personal.timestation.ui.AppRoot
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.ThemePreset
import com.personal.timestation.ui.theme.TimestationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** 从提醒通知点进来时要打开的日期；一次性消费，避免每次重建都跳回去。 */
    private var pendingEpochDay by mutableStateOf<Long?>(null)
    private var pendingOccurrenceId by mutableStateOf<String?>(null)

    /** 从计时通知点进来时要直接落到专注页。 */
    private var pendingTab by mutableStateOf<String?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as TimestationApp).container
        readIntent(savedInstanceState)

        // 启动即对齐一次：节假日 → 重复实例 → 闹钟登记。
        // 用户几天没开应用时，这一步把漏掉的日期补齐（M3-02）。
        lifecycleScope.launch(Dispatchers.IO) { container.syncAll() }

        // 计时状态对齐：正常计时、休息倒计时继续显示；被系统杀掉或重启的会话按 D06 自动结算。
        lifecycleScope.launch(Dispatchers.IO) { container.timerController.restore() }

        setContent {
            var preset by remember { mutableStateOf<ThemePreset?>(null) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                preset = ThemePreset.fromId(container.settingsRepository.themeId())
            }

            // 首次进入任务页时确认一次通知权限（API 33+ 需要运行时授权）。
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            // 主题读取很快；未就绪时只铺底色，避免先闪一下默认色，也不显示假内容。
            val resolved = preset
            if (resolved == null) {
                Box(Modifier.fillMaxSize().background(Palette.Background))
            } else {
                TimestationTheme(resolved) {
                    AppRoot(
                        container = container,
                        preset = resolved,
                        openEpochDay = pendingEpochDay,
                        openOccurrenceId = pendingOccurrenceId,
                        openTab = pendingTab,
                        onOpenHandled = {
                            pendingEpochDay = null
                            pendingOccurrenceId = null
                            pendingTab = null
                        },
                        onSelectTheme = { selected ->
                            preset = selected
                            scope.launch { container.settingsRepository.setThemeId(selected.id) }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(null)
    }

    private fun readIntent(savedInstanceState: Bundle?) {
        if (savedInstanceState != null) return
        pendingTab = intent?.getStringExtra(EXTRA_OPEN_TAB)
        val epochDay = intent?.getLongExtra(EXTRA_OPEN_EPOCH_DAY, Long.MIN_VALUE) ?: return
        if (epochDay != Long.MIN_VALUE) {
            pendingEpochDay = epochDay
            pendingOccurrenceId = intent?.getStringExtra(EXTRA_OPEN_OCCURRENCE_ID)
        }
    }

    companion object {
        const val EXTRA_OPEN_EPOCH_DAY = "open_epoch_day"
        const val EXTRA_OPEN_OCCURRENCE_ID = "open_occurrence_id"
        const val EXTRA_OPEN_TAB = "open_tab"
        const val TAB_FOCUS = "focus"
    }
}
