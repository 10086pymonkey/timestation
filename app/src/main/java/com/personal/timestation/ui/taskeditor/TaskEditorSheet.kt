package com.personal.timestation.ui.taskeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import com.personal.timestation.ui.components.editableSheetLayout
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.R
import com.personal.timestation.data.local.TagEntity
import com.personal.timestation.data.local.TimerMode
import com.personal.timestation.data.repository.RepeatSpec
import com.personal.timestation.data.repository.TaskDraft
import com.personal.timestation.data.repository.TaskSchedule
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dayLabel = DateTimeFormatter.ofPattern("M月d日")

/** 编辑器初始值。taskId 为空表示新建。 */
data class EditorSeed(
    val taskId: String? = null,
    val occurrenceId: String? = null,
    val title: String = "",
    val description: String = "",
    val date: LocalDate? = LocalDate.now(),
    val isTodo: Boolean = false,
    val colorArgb: Int? = null,
    val tagId: String? = null,
    val timerMode: String = TimerMode.NONE,
    val timerMinutes: Int? = null,
    val repeat: RepeatSpec? = null,
    val planEnd: LocalDate? = null,
    val reminderMinute: Int? = null,
) {
    val isEditing: Boolean get() = taskId != null
}

internal enum class Panel { MAIN, DATE, REPEAT, REMINDER, TIMER, COLOR, TAG }

internal enum class DateTarget { SCHEDULE, PLAN_END }

/**
 * 添加/编辑任务弹窗，按 UI-01（第二次改进最终稿）实现：
 * 左上是待办箱入口，右上添加/保存；中间标题与描述；日期快捷行四选一；
 * 工具行只显示图标：重复/提醒/计时/颜色/标签，设置重复后紧接显示截止（编辑重复计划结束日期），
 * 按钮组约占屏宽三分之二、等间距；编辑已有任务时“删除”独立靠最右，点击后由外层弹确认框。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorSheet(
    seed: EditorSeed,
    tags: List<TagEntity>,
    onDismiss: () -> Unit,
    onSave: (TaskDraft) -> Unit,
    onDelete: () -> Unit,
    onCreateTag: (String) -> Unit,
    onOpenInbox: () -> Unit,
) {
    var panel by remember { mutableStateOf(Panel.MAIN) }
    var dateTarget by remember { mutableStateOf(DateTarget.SCHEDULE) }

    EditorModal(onDismiss = onDismiss) {
        TaskEditorSheetContent(
            seed = seed,
            tags = tags,
            panel = panel,
            onPanelChange = { panel = it },
            dateTarget = dateTarget,
            onDateTargetChange = { dateTarget = it },
            onSave = onSave,
            onDelete = onDelete,
            onCreateTag = onCreateTag,
            onOpenInbox = onOpenInbox,
            showChildSheet = true,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorModal(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
        dragHandle = {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(
                    Modifier
                        .height(4.dp)
                        .fillMaxWidth(0.12f)
                        .background(Palette.Divider, RoundedCornerShape(2.dp))
                )
            }
        },
    ) {
        content()
    }
}

/** 弹层内容独立出来，便于在无真机时按同一套代码渲染截图。 */
@Composable
internal fun TaskEditorSheetContent(
    seed: EditorSeed,
    tags: List<TagEntity>,
    panel: Panel = Panel.MAIN,
    onPanelChange: (Panel) -> Unit = {},
    dateTarget: DateTarget = DateTarget.SCHEDULE,
    onDateTargetChange: (DateTarget) -> Unit = {},
    onSave: (TaskDraft) -> Unit,
    onDelete: () -> Unit,
    onCreateTag: (String) -> Unit,
    onOpenInbox: () -> Unit,
    showChildSheet: Boolean = false,
) {
    var title by remember(seed) { mutableStateOf(seed.title) }
    var description by remember(seed) { mutableStateOf(seed.description) }
    var date by remember(seed) { mutableStateOf(seed.date ?: LocalDate.now()) }
    var isTodo by remember(seed) { mutableStateOf(seed.isTodo) }
    var repeat by remember(seed) { mutableStateOf(seed.repeat) }
    var planEnd by remember(seed) { mutableStateOf(seed.planEnd) }
    var reminderMinute by remember(seed) { mutableStateOf(seed.reminderMinute) }
    var timerMode by remember(seed) { mutableStateOf(seed.timerMode) }
    var timerMinutes by remember(seed) { mutableStateOf(seed.timerMinutes) }
    var colorArgb by remember(seed) { mutableStateOf(seed.colorArgb) }
    var tagId by remember(seed) { mutableStateOf(seed.tagId) }

    val canSave = title.isNotBlank()

    /** 本次编辑中用户是否改过截止日期；仅改过的值参与提交前复核。 */
    var planEndTouched by remember(seed) { mutableStateOf(false) }
    /** 本次编辑中用户是否改过提醒；仅改过的值参与提交前复核。 */
    var reminderTouched by remember(seed) { mutableStateOf(false) }

    fun buildDraft(): TaskDraft = TaskDraft(
        title = title.trim(),
        description = description.trim().ifBlank { null },
        colorArgb = colorArgb,
        tagId = tagId,
        timerMode = timerMode,
        timerTargetMinutes = if (timerMode == TimerMode.COUNTDOWN) timerMinutes ?: 25 else null,
        schedule = if (isTodo) TaskSchedule.Inbox else TaskSchedule.OnDate(date),
        repeat = repeat,
        planEndEpochDay = if (repeat == null) null else planEnd?.toEpochDay(),
        reminderMinuteOfDay = reminderMinute,
        // 非重复任务没有有效的计划结束日，独立截止字段不再写入（第三次改进 §10）。
        dueEpochDay = null,
    )

    val focus = LocalFocusManager.current
    fun openPanel(target: Panel) {
        focus.clearFocus()
        onPanelChange(target)
    }
    if (showChildSheet || panel == Panel.MAIN) {
        EditorPanelLayout {
            MainPanel(
                    title = title,
                    onTitleChange = { title = it },
                    description = description,
                    onDescriptionChange = { description = it },
                    date = date,
                    isTodo = isTodo,
                    onPickToday = { date = LocalDate.now(); isTodo = false },
                    onPickTomorrow = { date = LocalDate.now().plusDays(1); isTodo = false },
                    onPickDate = { onDateTargetChange(DateTarget.SCHEDULE); openPanel(Panel.DATE) },
                    onPickTodo = { isTodo = true },
                    repeat = repeat,
                    reminderMinute = reminderMinute,
                    timerMode = timerMode,
                    colorArgb = colorArgb,
                    tagName = tags.firstOrNull { it.id == tagId }?.name,
                    planEnd = planEnd,
                    isEditing = seed.isEditing,
                    canSave = canSave,
                    onOpenInbox = { focus.clearFocus(); onOpenInbox() },
                    onOpenRepeat = { openPanel(Panel.REPEAT) },
                    onOpenReminder = { openPanel(Panel.REMINDER) },
                    onOpenTimer = { openPanel(Panel.TIMER) },
                    onOpenColor = { openPanel(Panel.COLOR) },
                    onOpenTag = { openPanel(Panel.TAG) },
                    onOpenPlanEnd = { onDateTargetChange(DateTarget.PLAN_END); openPanel(Panel.DATE) },
                    onSave = {
                        // 提交前复核：本次改过的截止/提醒若已失效，退回对应面板继续修改，不写入。
                        when {
                            planEndTouched && planEnd != null && planEnd!!.isBefore(LocalDate.now()) -> {
                                onDateTargetChange(DateTarget.PLAN_END)
                                openPanel(Panel.DATE)
                            }
                            reminderTouched && reminderInvalid(
                                minuteOfDay = reminderMinute,
                                date = date,
                                isTodo = isTodo,
                                repeat = repeat,
                            ) -> openPanel(Panel.REMINDER)
                            else -> onSave(buildDraft())
                        }
                    },
                    onDelete = onDelete,
                )
        }
    }

    if (panel == Panel.MAIN) return
    val childContent: @Composable () -> Unit = {
        EditorPanelLayout {
            Spacer(Modifier.height(Dimens.GapSm))
            when (panel) {
                Panel.MAIN -> Unit
                Panel.DATE -> DatePanel(
                    initial = if (dateTarget == DateTarget.PLAN_END) planEnd else date,
                    allowClear = dateTarget == DateTarget.PLAN_END,
                    // 截止日期不能早于今天：今天本身合法（第三次改进 P3）。
                    minDate = if (dateTarget == DateTarget.PLAN_END) LocalDate.now() else null,
                    onPick = { picked ->
                        if (dateTarget == DateTarget.PLAN_END) {
                            planEnd = picked
                            planEndTouched = true
                        } else {
                            date = picked
                            isTodo = false
                        }
                        onPanelChange(Panel.MAIN)
                    },
                    onClear = {
                        planEnd = null
                        planEndTouched = true
                        onPanelChange(Panel.MAIN)
                    },
                )

                Panel.REPEAT -> RepeatPanel(
                    current = repeat,
                    cutoff = planEnd,
                    onPick = { spec, end ->
                        repeat = spec
                        // 取消重复时同时清掉草稿里的计划结束日；重新开启需重新设置。
                        planEnd = if (spec == null) null else end
                        if (spec == null) planEndTouched = false else planEndTouched = true
                        onPanelChange(Panel.MAIN)
                    },
                )

                Panel.REMINDER -> ReminderPanel(
                    current = reminderMinute,
                    validate = { minute ->
                        !reminderInvalid(
                            minuteOfDay = minute,
                            date = date,
                            isTodo = isTodo,
                            repeat = repeat,
                        )
                    },
                    onPick = {
                        reminderMinute = it
                        reminderTouched = true
                        onPanelChange(Panel.MAIN)
                    },
                )

                Panel.TIMER -> TimerPanel(
                    mode = timerMode,
                    minutes = timerMinutes,
                    onPick = { mode, mins ->
                        timerMode = mode
                        timerMinutes = mins
                        onPanelChange(Panel.MAIN)
                    },
                )

                Panel.COLOR -> ColorPanel(
                    current = colorArgb,
                    onPick = { colorArgb = it; onPanelChange(Panel.MAIN) },
                )

                Panel.TAG -> TagPanel(
                    tags = tags,
                    current = tagId,
                    onPick = { tagId = it; onPanelChange(Panel.MAIN) },
                    onCreate = { name -> onCreateTag(name) },
                )
            }
        }
    }
    // 子窗口持有自己的遮罩、返回处理和拖动状态，父窗口始终保持展开。
    if (showChildSheet) {
        EditorModal(
            onDismiss = { onPanelChange(Panel.MAIN) },
            modifier = Modifier.testTag("task-editor-child"),
            content = childContent,
        )
    } else {
        childContent()
    }
}

@Composable
private fun EditorPanelLayout(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().editableSheetLayout(rememberScrollState()),
    ) {
        content()
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * 提醒时间是否已经过去（第三次改进 P3）。
 *
 * - 待办任务没有安排日期，沿用原提醒语义，不按今天判断；
 * - 重复任务总会有下一个满足的日期，不因今天已过而判无效；
 * - 非重复任务按"安排日期 + 时分"与设备本地时间比较；编辑过去日期的任务时不拦截。
 */
private fun reminderInvalid(
    minuteOfDay: Int?,
    date: LocalDate,
    isTodo: Boolean,
    repeat: RepeatSpec?,
): Boolean {
    if (minuteOfDay == null || isTodo || repeat != null) return false
    val today = LocalDate.now()
    if (date.isBefore(today)) return false
    val target = date.atStartOfDay().plusMinutes(minuteOfDay.toLong())
    return !target.isAfter(java.time.LocalDateTime.now())
}

@Composable
private fun MainPanel(    title: String,
    onTitleChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    date: LocalDate,
    isTodo: Boolean,
    onPickToday: () -> Unit,
    onPickTomorrow: () -> Unit,
    onPickDate: () -> Unit,
    onPickTodo: () -> Unit,
    repeat: RepeatSpec?,
    reminderMinute: Int?,
    timerMode: String,
    colorArgb: Int?,
    tagName: String?,
    planEnd: LocalDate?,
    isEditing: Boolean,
    canSave: Boolean,
    onOpenInbox: () -> Unit,
    onOpenRepeat: () -> Unit,
    onOpenReminder: () -> Unit,
    onOpenTimer: () -> Unit,
    onOpenColor: () -> Unit,
    onOpenTag: () -> Unit,
    onOpenPlanEnd: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val today = LocalDate.now()

    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenInbox)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_inbox),
                contentDescription = null,
                tint = Palette.Ink,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("待办箱", style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
        }
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (canSave) primary else primary.copy(alpha = 0.3f))
                .clickable(enabled = canSave, onClick = onSave)
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (isEditing) "保存" else "添加",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    BasicTextField(
        value = title,
        onValueChange = onTitleChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink),
        cursorBrush = SolidColor(primary),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box {
                if (title.isEmpty()) {
                    Text("任务标题", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Palette.Completed)
                }
                inner()
            }
        },
    )

    Spacer(Modifier.height(8.dp))

    BasicTextField(
        value = description,
        onValueChange = onDescriptionChange,
        textStyle = TextStyle(fontSize = 14.sp, color = Palette.Ink),
        cursorBrush = SolidColor(primary),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 24.dp, max = 96.dp),
        decorationBox = { inner ->
            Box {
                if (description.isEmpty()) {
                    Text("添加描述", fontSize = 14.sp, color = Palette.Completed)
                }
                inner()
            }
        },
    )

    Spacer(Modifier.height(14.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Divider))
    Spacer(Modifier.height(14.dp))

    // 日期快捷行：今天 / 明天 / 选择日期 / 待办
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Palette.Background)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val tomorrow = today.plusDays(1)
        DateChip(
            label = "今天",
            selected = !isTodo && date == today,
            onClick = onPickToday,
            modifier = Modifier.weight(1f),
        )
        DateChip(
            label = "明天",
            selected = !isTodo && date == tomorrow,
            onClick = onPickTomorrow,
            modifier = Modifier.weight(1f),
        )
        DateChip(
            label = if (!isTodo && date != today && date != tomorrow) date.format(dayLabel) else "选择日期",
            selected = !isTodo && date != today && date != tomorrow,
            onClick = onPickDate,
            modifier = Modifier.weight(1f),
        )
        DateChip(
            label = "待办",
            selected = isTodo,
            onClick = onPickTodo,
            modifier = Modifier.weight(1f),
        )
    }

    Spacer(Modifier.height(16.dp))

    // 设置工具行：图标组约占屏宽三分之二、六个等宽槽位、等间距；
    // 未设置重复时“截止”槽位留空但保持前五项位置；编辑已有任务时“删除”独立靠最右。
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.fillMaxWidth(2f / 3f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolEntry(
                icon = R.drawable.ic_repeat,
                label = "重复",
                active = repeat != null,
                onClick = onOpenRepeat,
                modifier = Modifier.weight(1f),
            )
            ToolEntry(
                icon = R.drawable.ic_bell,
                label = "提醒",
                active = reminderMinute != null,
                onClick = onOpenReminder,
                modifier = Modifier.weight(1f),
            )
            ToolEntry(
                icon = R.drawable.ic_clock_small,
                label = "计时",
                active = timerMode != TimerMode.NONE,
                onClick = onOpenTimer,
                modifier = Modifier.weight(1f),
            )
            ToolEntry(
                icon = R.drawable.ic_palette,
                label = "颜色",
                active = colorArgb != null,
                onClick = onOpenColor,
                modifier = Modifier.weight(1f),
            )
            ToolEntry(
                icon = R.drawable.ic_tag,
                label = "标签",
                active = tagName != null,
                onClick = onOpenTag,
                modifier = Modifier.weight(1f),
            )
            // “截止”直接编辑整个重复计划的结束日期；取消重复后该入口隐藏。
            if (repeat != null) {
                ToolEntry(
                    icon = R.drawable.ic_deadline,
                    label = "截止",
                    active = planEnd != null,
                    onClick = onOpenPlanEnd,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (isEditing) {
            Text(
                text = "删除",
                style = MaterialTheme.typography.labelLarge,
                color = Palette.Overdue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            )
        }
    }

    Spacer(Modifier.height(16.dp))
}

@Composable
private fun DateChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) primary.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) primary else Palette.Sub,
        )
    }
}

@Composable
private fun ToolEntry(
    icon: Int,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tint = if (active) primary else Palette.Sub
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (active) primary.copy(alpha = 0.12f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}
