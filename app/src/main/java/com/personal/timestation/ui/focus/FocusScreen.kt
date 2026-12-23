package com.personal.timestation.ui.focus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.timestation.data.local.TimerMode
import com.personal.timestation.di.AppContainer
import com.personal.timestation.timer.DurationPreset
import com.personal.timestation.timer.FocusEndReason
import com.personal.timestation.timer.FocusTaskOption
import com.personal.timestation.timer.FocusTimerState
import com.personal.timestation.timer.TimerController
import com.personal.timestation.timer.TimerPhase
import com.personal.timestation.ui.components.AppCard
import com.personal.timestation.ui.components.AppSheet
import com.personal.timestation.ui.components.CompactConfirmDialog
import com.personal.timestation.ui.components.SegmentedControl
import com.personal.timestation.ui.components.SheetSectionTitle
import com.personal.timestation.ui.components.TagChip
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette

/** 专注页（UI-03）。数字来自计时内核，按钮语义与 PRD 9.1 的四种状态一一对应。 */
@Composable
fun FocusRoute(
    container: AppContainer,
    viewModel: FocusViewModel = viewModel(
        factory = FocusViewModel.Factory(
            container.timerController,
            container.focusRepository,
            container.settingsRepository,
        )
    ),
) {
    val state by viewModel.timer.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()

    FocusScreen(
        state = state,
        tasks = tasks,
        onModeChange = viewModel::setMode,
        onSelectTask = viewModel::selectTask,
        onStart = viewModel::start,
        onPause = viewModel::pause,
        onResume = viewModel::resume,
        onFinish = viewModel::finish,
        onSkipRest = viewModel::skipRest,
    )
}

/**
 * 专注页（第二次改进 P10 最终稿）：顶部模式切换栏、任务关联卡、居中的核心计时区、
 * 底部控制区。圆环、格言与控制区共用同一中轴，两种模式布局一致，切换不跳动。
 * 番茄到时自动进入休息、休息结束自动开始下一轮；「结束」终止整个循环并立即回到未开始。
 */
@Composable
fun FocusScreen(
    state: FocusTimerState,
    tasks: List<FocusTaskOption>,
    onModeChange: (String) -> Unit = {},
    onSelectTask: (FocusTaskOption?) -> Unit = {},
    onStart: () -> Unit = {},
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onFinish: () -> Unit = {},
    onSkipRest: () -> Unit = {},
) {
    val primary = MaterialTheme.colorScheme.primary
    val noticeDeadline = state.shortFocusNoticeUntil
    var showShortFocusNotice by remember(noticeDeadline) {
        mutableStateOf(noticeDeadline != null && noticeDeadline > android.os.SystemClock.elapsedRealtime())
    }
    androidx.compose.runtime.LaunchedEffect(noticeDeadline) {
        if (noticeDeadline != null) {
            kotlinx.coroutines.delay((noticeDeadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            showShortFocusNotice = false
        }
    }
    var showPicker by remember { mutableStateOf(false) }
    // 结束确认（第三次改进 P8）：实际专注超过 5 秒才弹；记录弹窗打开时的阶段，
    // 阶段变化（到时自动进入休息/结束）即视为旧弹窗失效，自动关闭。
    var finishConfirmPhase by remember { mutableStateOf<TimerPhase?>(null) }
    if (finishConfirmPhase != null && finishConfirmPhase != state.phase) {
        finishConfirmPhase = null
    }

    androidx.compose.runtime.LaunchedEffect(state.isInProgress) {
        if (state.isInProgress) showPicker = false
    }
    if (showPicker && !state.isInProgress) {
        TaskPickerSheet(
            tasks = tasks,
            selectedTaskId = state.taskId,
            onDismiss = { showPicker = false },
            onPick = {
                onSelectTask(it)
                showPicker = false
            },
        )
    }

    val shortViewport = LocalConfiguration.current.screenHeightDp < 480
    val scrollModifier = if (shortViewport) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(scrollModifier)
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(10.dp))

        SegmentedControl(
            options = listOf("番茄计时", "正计时"),
            selectedIndex = if (state.mode == TimerMode.STOPWATCH) 1 else 0,
            onSelect = { index ->
                onModeChange(if (index == 0) TimerMode.COUNTDOWN else TimerMode.STOPWATCH)
            },
        )

        Spacer(Modifier.height(10.dp))
        LinkCard(
            state = state,
            onClick = { showPicker = true },
        )

        // 核心计时区在剩余可用空间内整体居中；底部导航与状态栏不计入可用区域。
        Spacer(if (shortViewport) Modifier.height(Dimens.GapMd) else Modifier.weight(0.8f))

        val centerLabel = centerLabelOf(state)
        val centerValue = centerValueOf(state)
        val progress = progressOf(state)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            TimerRing(progress = progress, primary = primary) {
                Text(centerLabel, fontSize = 13.sp, color = Palette.Sub)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = centerValue,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.Ink,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = state.motto,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Sub,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        val notice = state.notice
        if (notice != null) {
            Spacer(Modifier.height(Dimens.GapSm))
            Text(
                text = notice,
                style = MaterialTheme.typography.labelSmall,
                color = if (notice.contains("中断")) Palette.Overdue else Palette.CompletedGreen,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 格言到导航栏之间的弹性留白均分到按钮行上下，保持计时区位置。
        val noticeSpace = if (shortViewport) Modifier.padding(vertical = Dimens.GapSm) else Modifier.weight(0.5f)
        Box(noticeSpace.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val noticeVisible = showShortFocusNotice && state.phase == TimerPhase.IDLE
            if (noticeVisible || shortViewport) {
                Text(
                    if (noticeVisible) "专注不足5秒，未计入统计" else " ",
                    color = Palette.Overdue,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ControlRow(
            state = state,
            primary = primary,
            onStart = onStart,
            onPause = onPause,
            onResume = onResume,
            onFinish = {
                // 运行/暂停/休息阶段：超过 5 秒先确认，≤5 秒沿用原来的直接结束。
                if (state.requiresFinishConfirm) {
                    finishConfirmPhase = state.phase
                } else {
                    onFinish()
                }
            },
            onSkipRest = onSkipRest,
        )

        if (state.phase == TimerPhase.FINISHED) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = footerTextOf(state),
                style = MaterialTheme.typography.labelSmall,
                color = resultColorOf(state),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!shortViewport) Spacer(Modifier.weight(0.5f))
        Spacer(Modifier.height(Dimens.GapXl))
    }

    finishConfirmPhase?.let { phase ->
        CompactConfirmDialog(
            title = "结束计时",
            onConfirm = {
                finishConfirmPhase = null
                // 阶段未变才结算，避免旧弹窗作用到已经切换的轮次或新会话。
                if (state.phase == phase) onFinish()
            },
            onDismiss = { finishConfirmPhase = null },
        )
    }
}

/**
 * 25 分钟 / 35 分钟 / 自定义整排按钮已按第二次改进 P10 删除；
 * 时长来源：专注页直接启动读“专注设置”的自定义时长，任务卡启动用任务时长。
 */

/** 关联任务：紧凑单行，名称与右侧箭头/状态垂直居中，不再挂副说明。 */
@Composable
private fun LinkCard(state: FocusTimerState, onClick: () -> Unit) {
    AppCard(
        modifier = Modifier.clickable(enabled = !state.isInProgress, onClick = onClick),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        state.taskColorArgb?.let { Color(it) }
                            ?: if (state.linked) MaterialTheme.colorScheme.primary else Palette.Divider
                    )
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = state.taskTitle ?: "未关联任务",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 右侧状态使用同一个测量边界，切换标签与箭头时任务卡高度不变。
            Box(contentAlignment = Alignment.CenterEnd) {
                Text("›", fontSize = 18.sp, color = if (state.isInProgress) Color.Transparent else Palette.Sub,
                    modifier = if (state.isInProgress) Modifier.clearAndSetSemantics {} else Modifier)
                when (state.phase) {
                    TimerPhase.RUNNING -> TagChip(text = "运行中")
                    TimerPhase.PAUSED -> TagChip(text = "已暂停")
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun ControlRow(
    state: FocusTimerState,
    primary: Color,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onSkipRest: () -> Unit,
) {
    val secondaryEnabled: Boolean
    var secondaryAction: () -> Unit = {}

    val primaryLabel: String
    var primaryAction: () -> Unit = onStart
    var primaryEnabled = true

    when (state.phase) {
        TimerPhase.IDLE -> {
            // 未开始时结束为禁用态；结束会终止整个循环。
            secondaryEnabled = false
            primaryLabel = "开始"
            primaryAction = onStart
        }
        TimerPhase.RUNNING -> {
            secondaryEnabled = true
            secondaryAction = onFinish
            primaryLabel = "暂停"
            primaryAction = onPause
        }
        TimerPhase.PAUSED -> {
            secondaryEnabled = true
            secondaryAction = onFinish
            primaryLabel = "继续"
            primaryAction = onResume
        }
        // 自动循环下不再有等待用户的“已结束”停留态；
        // 异常中断恢复出的 FINISHED 保留开始入口。
        TimerPhase.FINISHED -> {
            secondaryEnabled = false
            primaryLabel = "开始"
            primaryAction = onStart
        }
        TimerPhase.RESTING -> {
            // 休息阶段：结束会终止整个循环；也可直接跳过休息进入下一轮。
            secondaryEnabled = true
            secondaryAction = onFinish
            primaryLabel = "跳过休息"
            primaryAction = onSkipRest
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.GapMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(Palette.Divider.copy(alpha = if (secondaryEnabled) 0.9f else 0.4f))
                .semantics { contentDescription = "结束计时" }
                .clickable(enabled = secondaryEnabled, role = Role.Button, onClick = secondaryAction),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (state.phase == TimerPhase.FINISHED) MaterialTheme.colorScheme.primary else Palette.Completed)
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(if (primaryEnabled) primary else primary.copy(alpha = 0.35f))
                .clickable(enabled = primaryEnabled, onClick = primaryAction),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = primaryLabel,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
            )
        }
    }
}

private fun centerLabelOf(state: FocusTimerState): String = when (state.phase) {
    TimerPhase.RESTING -> "休息中"
    TimerPhase.FINISHED -> "本次专注"
    TimerPhase.PAUSED -> "已暂停"
    else -> if (state.mode == TimerMode.STOPWATCH) "已专注" else "剩余时间"
}

private fun centerValueOf(state: FocusTimerState): String = when (state.phase) {
    TimerPhase.RESTING -> formatClock(state.restRemainingMillis ?: 0L)
    TimerPhase.FINISHED -> formatClock(state.elapsedMillis, roundUp = false)
    else -> {
        val remaining = state.remainingMillis
        if (remaining != null) formatClock(remaining) else formatClock(state.elapsedMillis, roundUp = false)
    }
}

private fun progressOf(state: FocusTimerState): Float = when (state.phase) {
    TimerPhase.RESTING -> {
        val planned = state.restPlannedMillis
        if (planned > 0) (state.restRemainingMillis ?: 0L).toFloat() / planned else 0f
    }
    else -> {
        val planned = state.plannedMillis
        // 正计时不给固定的完成比例，避免伪造进度（PRD 9.1）。
        if (state.mode == TimerMode.STOPWATCH || planned <= 0L) 0f
        else (state.elapsedMillis.toFloat() / planned).coerceIn(0f, 1f)
    }
}

private fun footerTextOf(state: FocusTimerState): String {
    val result = state.result
    return when (state.phase) {
        TimerPhase.FINISHED -> {
            if (result == null) {
                "本次专注 0 秒，未计入统计"
            } else {
                val prefix = when (result.endReason) {
                    FocusEndReason.ABNORMAL -> "异常中断，已保存"
                    FocusEndReason.TARGET_REACHED -> "到时结束"
                    else -> "本次专注"
                }
                val duration = formatDurationCn(result.effectiveMillis)
                val suffix = if (result.counted) "已计入统计" else "未计入统计"
                "$prefix $duration · $suffix"
            }
        }
        else -> ""
    }
}

@Composable
private fun resultColorOf(state: FocusTimerState): Color {
    val result = state.result
    return when {
        state.phase == TimerPhase.FINISHED && result != null && result.counted -> Palette.CompletedGreen
        state.phase == TimerPhase.FINISHED && result != null -> Palette.Overdue
        else -> Palette.Sub
    }
}

private fun formatClock(millis: Long, roundUp: Boolean = true): String {
    val totalSeconds = if (roundUp) {
        (millis.coerceAtLeast(0L) + 999) / 1000
    } else {
        millis.coerceAtLeast(0L) / 1000
    }
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
}

/** 结果文案用「分/秒」，与统计页的时长表达一致。 */
private fun formatDurationCn(millis: Long): String {
    val totalSeconds = millis.coerceAtLeast(0L) / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return if (minutes > 0) "${minutes}分${seconds}秒" else "${seconds}秒"
}

@Composable
private fun TimerRing(
    progress: Float,
    primary: Color,
    center: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier.size(236.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = primary.copy(alpha = 0.12f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (progress > 0f) {
                drawArc(
                    color = primary,
                    startAngle = -90f,
                    sweepAngle = 360f * progress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { center() }
    }
}

/** 自定义时长编辑入口已随预设行移除；专注设置中的自定义番茄时长是唯一编辑处。 */

@Composable
private fun TaskPickerSheet(
    tasks: List<FocusTaskOption>,
    selectedTaskId: String?,
    onDismiss: () -> Unit,
    onPick: (FocusTaskOption?) -> Unit,
) {
    AppSheet(title = "关联任务", onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState())
        ) {
            PickerRow(
                title = "不关联任务",
                color = Palette.Divider,
                selected = selectedTaskId == null,
                onClick = { onPick(null) },
            )
            tasks.forEach { task ->
                PickerRow(
                    title = task.title,
                    color = task.colorArgb?.let { Color(it) } ?: Palette.Divider,
                    selected = task.taskId == selectedTaskId,
                    onClick = { onPick(task) },
                )
            }
            if (tasks.isEmpty()) {
                Spacer(Modifier.height(Dimens.GapLg))
                Text(
                    text = "还没有任务，先在清单里添加一个。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Sub,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun PickerRow(
    title: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.RadiusChip))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(Dimens.GapMd))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Text("已选", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** 专注设置：从"清单 → 菜单 → 设置 → 专注设置"进入。
 *  第二次改进 P10：休息时长整项与其说明已删除，休息节奏由自动循环规则固定。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusSettingsSheet(
    motto: String,
    customMinutes: Int,
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit,
) {
    var mottoText by remember { mutableStateOf(motto) }
    var custom by remember { mutableIntStateOf(customMinutes) }
    var customText by remember { mutableStateOf(customMinutes.toString()) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val close = {
        keyboard?.hide()
        focus.clearFocus()
        onDismiss()
    }
    BackHandler(enabled = !WindowInsets.isImeVisible, onBack = close)

    // 与设置页共用 Activity 窗口。键盘边距作用于面板外部，标题、内容和底边一起上移。
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.32f))
                .clickable(interactionSource = null, indication = null, onClick = close)
                .semantics { contentDescription = "关闭专注设置" },
        )
        Box(
            Modifier.matchParentSize().windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet))
                    .background(Palette.Surface)
                    .semantics { paneTitle = "专注设置" }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent()
                        }
                    },
            ) {
                Box(
                    Modifier.fillMaxWidth().height(14.dp).pointerInput(close) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = { if (distance > 48.dp.toPx()) close() },
                        ) { change, amount ->
                            change.consume()
                            distance += amount
                        }
                    },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Spacer(
                        Modifier.height(4.dp).fillMaxWidth(0.12f)
                            .background(Palette.Divider, RoundedCornerShape(2.dp)),
                    )
                }
                Column(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = Dimens.ScreenPadding)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "专注设置", style = MaterialTheme.typography.titleMedium,
                            color = Palette.Ink, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            val parsed = customText.toIntOrNull()
                                ?.coerceIn(TimerController.MIN_MINUTES, TimerController.MAX_MINUTES) ?: custom
                            keyboard?.hide()
                            focus.clearFocus()
                            onSave(mottoText.ifBlank { FocusTimerState.DEFAULT_MOTTO }, parsed)
                        }) {
                            Text("保存", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Spacer(Modifier.height(Dimens.GapSm))
                    FocusSettingsFields(
                        motto = mottoText,
                        onMottoChange = { mottoText = it.take(40) },
                        minutes = customText,
                        onMinutesChange = { text ->
                            customText = text.filter { it.isDigit() }.take(3)
                            customText.toIntOrNull()?.let {
                                custom = it.coerceIn(TimerController.MIN_MINUTES, TimerController.MAX_MINUTES)
                            }
                        },
                        onStep = { delta ->
                            custom = (custom + delta).coerceIn(TimerController.MIN_MINUTES, TimerController.MAX_MINUTES)
                            customText = custom.toString()
                        },
                    )
                    Spacer(Modifier.height(Dimens.GapLg))
                }
            }
        }
    }
}

@Composable
private fun FocusSettingsFields(
    motto: String,
    onMottoChange: (String) -> Unit,
    minutes: String,
    onMinutesChange: (String) -> Unit,
    onStep: (Int) -> Unit,
) {
    SheetSectionTitle("格言")
    androidx.compose.foundation.text.BasicTextField(
        value = motto,
        onValueChange = onMottoChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Ink),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.RadiusChip))
            .background(Palette.Background)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    )
    Spacer(Modifier.height(Dimens.GapLg))
    SheetSectionTitle("自定义番茄时长（1–180 分钟）")
    BasicNumberRow(
        value = minutes,
        onChange = onMinutesChange,
        onStep = onStep,
    )
}

@Composable
private fun BasicNumberRow(
    value: String,
    onChange: (String) -> Unit,
    onStep: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepperButton("−") { onStep(-5) }
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = Dimens.GapMd)
                .clip(RoundedCornerShape(Dimens.RadiusChip))
                .background(Palette.Background)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = Palette.Ink),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        StepperButton("+") { onStep(5) }
    }
}

@Composable
private fun StepperButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Palette.Background)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 18.sp, color = if (enabled) Palette.Ink else Palette.Completed)
    }
}
