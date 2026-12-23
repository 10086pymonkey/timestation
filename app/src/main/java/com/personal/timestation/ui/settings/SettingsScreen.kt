package com.personal.timestation.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.BuildConfig
import com.personal.timestation.R
import com.personal.timestation.data.backup.BackupManager
import com.personal.timestation.di.AppContainer
import com.personal.timestation.timer.FocusTimerState
import com.personal.timestation.ui.components.AppCard
import com.personal.timestation.ui.components.DividerLine
import com.personal.timestation.ui.components.SettingsRow
import com.personal.timestation.ui.focus.FocusSettingsSheet
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.ThemePreset

/**
 * 设置页（P8）：主题色收成一行，点击后打开六种配色列表；
 * 其余设置项压成单行，只保留名称与右侧实际操作/状态。
 */
@Composable
fun SettingsScreen(
    current: ThemePreset,
    onSelectTheme: (ThemePreset) -> Unit,
    onBack: () -> Unit,
    container: AppContainer,
) {
    val context = LocalContext.current
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(container))
    val ui by viewModel.ui.collectAsStateWithLifecycle()

    var showFocusSettings by remember { mutableStateOf(false) }
    var showTheme by remember { mutableStateOf(false) }

    // 系统文件选择器（PRD 13：用户自行保管文件，无需账号）。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::exportBackup) }
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::precheckRestore) }

    // 恢复确认框：预检通过后展示文件摘要和数据替换说明。
    ui.backup.pendingRestoreSummary?.let { pending ->
        RestoreConfirmDialog(
            summary = pending,
            busy = ui.backup.busy,
            onConfirm = { viewModel.confirmRestore() },
            onDismiss = { viewModel.cancelRestore() },
        )
    }

    if (showTheme) {
        ThemeSheet(
            current = current,
            onPick = { preset ->
                showTheme = false
                onSelectTheme(preset)
            },
            onDismiss = { showTheme = false },
        )
    }

    LaunchedEffect(Unit) { viewModel.loadHealth(context) }
    // 从系统设置页返回时重新读一次状态，避免显示过期结论。
    LifecycleResumeEffect(Unit) {
        viewModel.loadHealth(context)
        onPauseOrDispose { }
    }
    Box(Modifier.fillMaxSize()) {
        SettingsContent(
            modifier = if (showFocusSettings) Modifier.clearAndSetSemantics {} else Modifier,
            current = current,
            ui = ui,
            onBack = onBack,
            onTheme = { showTheme = true },
            onFocus = { showFocusSettings = true },
            onExport = {
                if (!ui.backup.busy) exportLauncher.launch(BackupManager.suggestedFileName())
            },
            onRestore = {
                viewModel.requestRestore {
                    restoreLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                }
            },
            onRefreshHolidays = { viewModel.refreshHolidays(context) },
        )
        if (showFocusSettings) {
            var values by remember { mutableStateOf<Pair<String, Int>?>(null) }
            LaunchedEffect(Unit) {
                values = (container.settingsRepository.motto() ?: FocusTimerState.DEFAULT_MOTTO) to
                    container.settingsRepository.customMinutes()
            }
            values?.let { (motto, minutes) ->
                FocusSettingsSheet(
                    motto = motto,
                    customMinutes = minutes,
                    onDismiss = { showFocusSettings = false },
                    onSave = { text, customMinutes ->
                        showFocusSettings = false
                        viewModel.saveFocusSettings(text, customMinutes)
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsContent(
    modifier: Modifier,
    current: ThemePreset,
    ui: SettingsUi,
    onBack: () -> Unit,
    onTheme: () -> Unit,
    onFocus: () -> Unit,
    onExport: () -> Unit,
    onRestore: () -> Unit,
    onRefreshHolidays: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(Dimens.GapSm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 22.sp, color = Palette.Ink)
            }
            Spacer(Modifier.width(Dimens.GapSm))
            Text("设置", style = MaterialTheme.typography.headlineSmall, color = Palette.Ink)
        }
        Spacer(Modifier.height(Dimens.GapLg))

        AppCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            SettingsRow(
                title = "主题色",
                onClick = onTheme,
                trailing = {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(current.primary)
                    )
                },
            )
            DividerLine(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "专注设置",
                valueText = "去设置",
                onClick = onFocus,
            )
            DividerLine(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "导出备份",
                valueText = if (ui.backup.busy) "处理中…" else "导出",
                onClick = onExport,
            )
            DividerLine(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "从备份恢复",
                valueText = if (ui.backup.busy) "处理中…" else "选择文件",
                onClick = onRestore,
            )
        }

        ReminderSectionHeading(ui.backup.notice)

        AppCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            SettingsRow(
                title = "通知",
                valueText = if (ui.health.notificationsEnabled) "已开启" else "去开启",
                onClick = { runCatching { context.startActivity(SettingsIntents.appNotificationSettings(context)) } },
            )
            DividerLine(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "精确提醒",
                valueText = if (ui.health.exactAlarmAllowed) "可用" else "去授权",
                onClick = {
                    SettingsIntents.exactAlarmSettings(context)?.let {
                        runCatching { context.startActivity(it) }
                    }
                },
            )
            DividerLine(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "后台运行",
                valueText = if (ui.health.ignoringBatteryOptimizations) "已允许" else "去设置",
                onClick = {
                    runCatching { context.startActivity(SettingsIntents.batteryOptimizationSettings(context)) }
                },
            )
            DividerLine(Modifier.padding(horizontal = 16.dp))
            SettingsRow(
                title = "节假日与调休",
                valueText = if (ui.refreshing) "更新中…" else "立即更新",
                onClick = onRefreshHolidays,
            )
        }
        if (ui.message != null) {
            Spacer(Modifier.height(Dimens.GapSm))
            Text(ui.message!!, style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
        }

        Spacer(Modifier.height(Dimens.GapLg))
        AppCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            SettingsRow(title = "版本", valueText = BuildConfig.VERSION_NAME)
        }
        Spacer(Modifier.height(Dimens.GapXl))
    }
}

@Composable
internal fun ReminderSectionHeading(notice: BackupUi.Notice?) {
    val titleStyle = MaterialTheme.typography.titleSmall
    val noticeStyle = MaterialTheme.typography.labelSmall
    val minRowHeight = with(LocalDensity.current) {
        maxOf(titleStyle.lineHeight.toDp(), noticeStyle.lineHeight.toDp() * 2)
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .padding(top = Dimens.GapMd, bottom = Dimens.GapSm)
            .heightIn(min = minRowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("提醒与节假日", style = titleStyle, color = Palette.Ink)
        Box(
            modifier = Modifier.weight(1f).padding(start = Dimens.GapSm, end = 16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (notice != null) {
                Text(
                    notice.text,
                    style = noticeStyle,
                    color = if (notice.isError) {
                        Palette.Overdue.copy(alpha = 0.88f).compositeOver(Palette.Ink)
                    } else {
                        Palette.Sub
                    },
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

/** 六种预设主题色的选择列表；选中即生效并保存，主页面只显示当前色块。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeSheet(
    current: ThemePreset,
    onPick: (ThemePreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Dimens.ScreenPadding),
        ) {
            Text("主题色", style = MaterialTheme.typography.titleMedium, color = Palette.Ink)
            Spacer(Modifier.height(Dimens.GapMd))
            AppCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                ThemePreset.entries.forEachIndexed { index, preset ->
                    ThemeRow(
                        preset = preset,
                        selected = preset == current,
                        onClick = { onPick(preset) },
                    )
                    if (index != ThemePreset.entries.lastIndex) {
                        DividerLine(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
            Spacer(Modifier.height(Dimens.GapLg))
        }
    }
}

@Composable
private fun RestoreConfirmDialog(
    summary: BackupUi.BackupSummaryLite,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("恢复这份备份？") },
        text = {
            Column {
                Text(
                    "备份于 ${formatSyncTime(summary.exportedAtEpochMillis)}，" +
                        "共 ${summary.totalRows} 条记录。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "恢复会用备份内容替换当前全部数据：任务、专注记录、统计与设置都会变成备份时的样子，未包含在备份里的数据会丢失。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Overdue,
                )
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onConfirm, enabled = !busy) { Text("确认恢复") }
                TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
            }
        },
    )
}

@Composable
private fun ThemeRow(preset: ThemePreset, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(preset.primary)
        )
        Spacer(Modifier.width(Dimens.GapMd))
        Text(
            text = preset.label,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Ink,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(preset.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = "已选择",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}
