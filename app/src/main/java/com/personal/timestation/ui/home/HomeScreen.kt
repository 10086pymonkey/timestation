package com.personal.timestation.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.timestation.R
import com.personal.timestation.data.local.CheckInType
import com.personal.timestation.data.repository.EditScope
import com.personal.timestation.data.repository.TaskDraft
import com.personal.timestation.data.repository.TaskRepository
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.components.CompactConfirmDialog
import com.personal.timestation.ui.components.EmptyState
import com.personal.timestation.ui.components.SectionHeader
import com.personal.timestation.ui.components.WeekDateStrip
import com.personal.timestation.ui.components.WeekdayHeader
import com.personal.timestation.ui.tags.TagManagerSheet
import com.personal.timestation.ui.taskeditor.TaskEditorSheet
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val monthFormatter = DateTimeFormatter.ofPattern("yyyy年M月")

/** 编辑器保存/删除时待确认的作用范围。 */
private sealed interface ScopePrompt {
    data class Save(val draft: TaskDraft) : ScopePrompt
    data object Delete : ScopePrompt
}

@Composable
fun HomeRoute(
    repository: TaskRepository,
    onOpenSettings: () -> Unit,
    sync: suspend () -> Unit = {},
    checkInRepository: com.personal.timestation.data.repository.CheckInRepository? = null,
    listOrderRepository: com.personal.timestation.data.repository.ListOrderRepository? = null,
    /** 任务卡片上的计时入口：按任务配置启动专注并切到专注页。 */
    onStartFocus: (TaskCard) -> Unit = {},
    /** 从通知点进来时要直接跳到那条任务所在的日期。 */
    openEpochDay: Long? = null,
    openOccurrenceId: String? = null,
    onOpenHandled: () -> Unit = {},
    viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.Factory(
            repository,
            checkInRepository,
            listOrderRepository,
            sync,
        )
    ),
) {
    val selectedDate by viewModel.selectedDate.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val todos by viewModel.todos.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val editors by viewModel.editors.collectAsStateWithLifecycle()
    val backfill by viewModel.backfillTarget.collectAsStateWithLifecycle()
    val positions by viewModel.listPositions.collectAsStateWithLifecycle()

    var showInbox by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    // 重复任务的保存/删除需要先问作用范围（PRD 6.3）。
    var scopePrompt by remember { mutableStateOf<ScopePrompt?>(null) }

    var highlightId by remember { mutableStateOf<String?>(null) }
    // 删除任务必须二次确认：只有点“确认”才进入原有删除流程（第二次改进 5.1）。
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(openEpochDay, openOccurrenceId) {
        if (openEpochDay != null) {
            viewModel.selectDate(LocalDate.ofEpochDay(openEpochDay))
            highlightId = openOccurrenceId
            onOpenHandled()
        }
    }
    // 高亮只保留几秒，避免一直闪。
    LaunchedEffect(highlightId) {
        if (highlightId != null) {
            kotlinx.coroutines.delay(3_000)
            highlightId = null
        }
    }

    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = LocalDate.now() }
    LaunchedEffect(today) {
        val midnight = today.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
        kotlinx.coroutines.delay((midnight.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1))
        today = LocalDate.now()
    }

    HomeScreen(
        today = today,
        selectedDate = selectedDate,
        tasks = tasks,
        positions = positions,
        onSelectDate = viewModel::selectDate,
        onSwipeWeek = viewModel::swipeWeek,
        onToggleComplete = viewModel::toggleComplete,
        onOpenTask = viewModel::openEdit,
        onReorderEntries = viewModel::reorderEntries,
        onAddTask = viewModel::openCreate,
        onOpenInbox = { showInbox = true },
        onOpenTags = { showTags = true },
        onCheckIn = { type -> viewModel.checkIn(type) },
        onOpenSettings = onOpenSettings,
        onStartFocus = onStartFocus,
        highlightOccurrenceId = highlightId,
    )

    editors.forEachIndexed { index, ui ->
        androidx.compose.runtime.key(index, ui.seed.taskId, ui.seed.occurrenceId) {
            TaskEditorSheet(
                seed = ui.seed,
                // 实时标签列表：新建标签后当前弹层立刻可选，草稿不丢。
                tags = tags,
                onDismiss = viewModel::closeEditor,
                onSave = { draftValue ->
                    if (ui.isRecurring) scopePrompt = ScopePrompt.Save(draftValue) else viewModel.saveEditor(draftValue)
                },
                onDelete = { showDeleteConfirm = true },
                onCreateTag = viewModel::createTag,
                onOpenInbox = { showInbox = true },
            )
        }
    }

    if (showInbox) {
        TodoInboxSheet(
            todos = todos,
            onDismiss = { showInbox = false },
            onDeleteTask = viewModel::deleteInboxTask,
            onOpenTask = { card ->
                showInbox = false
                viewModel.openInboxTask(card)
            },
        )
    }

    if (backfill != null) {
        BackfillTimeSheet(
            onDismiss = viewModel::cancelBackfill,
            onConfirm = viewModel::confirmBackfill,
        )
    }

    scopePrompt?.let { prompt ->
        ScopePickSheet(
            title = if (prompt is ScopePrompt.Save) "修改重复任务" else "删除重复任务",
            firstLabel = if (prompt is ScopePrompt.Save) "只改这一次" else "只删除这一次",
            secondLabel = if (prompt is ScopePrompt.Save) "改这一次及以后" else "删除这一次及以后",
            firstHint = if (prompt is ScopePrompt.Save) "只改这一天，其它日期不变" else "只删这一天，其它日期不受影响",
            secondHint = if (prompt is ScopePrompt.Save) {
                "影响这一天及之后，过去的记录不动"
            } else {
                "这一天起不再重复，已完成的记录保留"
            },
            onDismiss = { scopePrompt = null },
            onPick = { scope ->
                scopePrompt = null
                when (prompt) {
                    is ScopePrompt.Save -> viewModel.saveEditor(prompt.draft, scope)
                    ScopePrompt.Delete -> viewModel.deleteEditedTask(scope)
                }
            },
        )
    }

    if (showDeleteConfirm) {
        var confirmConsumed by remember { mutableStateOf(false) }
        DeleteTaskConfirmDialog(
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                if (!confirmConsumed) {
                    confirmConsumed = true
                    showDeleteConfirm = false
                    val recurring = editors.lastOrNull()?.isRecurring ?: false
                    if (recurring) scopePrompt = ScopePrompt.Delete else viewModel.deleteEditedTask()
                }
            },
        )
    }

    if (showTags) {
        TagManagerSheet(
            tags = tags,
            onDismiss = { showTags = false },
            onDelete = viewModel::deleteTag,
            onCreate = viewModel::createTag,
            onRename = viewModel::renameTag,
        )
    }
}

@Composable
fun HomeScreen(
    selectedDate: LocalDate,
    tasks: List<TaskCard>,
    positions: Map<String, Int> = emptyMap(),
    onSelectDate: (LocalDate) -> Unit,
    onSwipeWeek: (Int) -> Unit,
    onToggleComplete: (TaskCard) -> Unit,
    onOpenTask: (TaskCard) -> Unit,
    onReorderEntries: (List<String>) -> Unit = {},
    onOpenSettings: () -> Unit,
    onAddTask: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenTags: () -> Unit,
    onCheckIn: (String) -> Unit = {},
    onStartFocus: (TaskCard) -> Unit = {},
    highlightOccurrenceId: String? = null,
    today: LocalDate = LocalDate.now(),
) {
    val weekStart = weekStartOf(selectedDate)
    val completedCount = tasks.count { it.completed }
    val canAddTask = !selectedDate.isBefore(today)
    val orderedTasks = remember(tasks, positions) {
        tasks.sortedWith(compareBy({ positions[it.taskId] ?: Int.MAX_VALUE }, { it.sortOrder }))
    }
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.padding(horizontal = Dimens.ScreenPadding)) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 打卡入口：点击后在按钮下方展开“早起打卡/睡觉打卡”锚定菜单（第二次改进 P3）。
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        var checkInMenuOpen by remember { mutableStateOf(false) }
                        Text(
                            text = "打卡",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Ink,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { checkInMenuOpen = true }
                                .padding(vertical = 4.dp, horizontal = 2.dp),
                        )
                        DropdownMenu(
                            expanded = checkInMenuOpen,
                            onDismissRequest = { checkInMenuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("早起打卡") },
                                onClick = {
                                    checkInMenuOpen = false
                                    onCheckIn(CheckInType.EARLY)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("睡觉打卡") },
                                onClick = {
                                    checkInMenuOpen = false
                                    onCheckIn(CheckInType.SLEEP)
                                },
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        // 年月必须单行居中：窄屏或放大字号时按可用宽度缩字号，不折行、不省略。
                        Text(
                            text = selectedDate.format(monthFormatter),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Ink,
                            maxLines = 1,
                            softWrap = false,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 13.sp,
                                maxFontSize = 19.sp,
                            ),
                        )
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { menuOpen = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_menu),
                                    contentDescription = "菜单",
                                    tint = Palette.Ink,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("标签管理") },
                                    onClick = {
                                        menuOpen = false
                                        onOpenTags()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("待办箱") },
                                    onClick = {
                                        menuOpen = false
                                        onOpenInbox()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("设置") },
                                    onClick = {
                                        menuOpen = false
                                        onOpenSettings()
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                WeekdayHeader()
                Spacer(Modifier.height(2.dp))
                WeekDateStrip(
                    weekStart = weekStart,
                    selected = selectedDate,
                    today = today,
                    onSelect = onSelectDate,
                    onSwipeWeek = onSwipeWeek,
                )
                Spacer(Modifier.height(14.dp))
                SectionHeader(
                    title = if (selectedDate == today) "今日任务" else "当日任务",
                    trailing = "$completedCount/${tasks.size} 已完成",
                    trailingColor = if (tasks.isEmpty()) Palette.Sub else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(10.dp))
            }

            if (tasks.isEmpty()) {
                EmptyState(
                    title = "这一天还没有任务",
                    description = if (canAddTask) "点右下角的加号添加第一条" else null,
                    icon = painterResource(R.drawable.nav_calendar),
                )
            } else {
                key(selectedDate) {
                    TaskList(
                        tasks = orderedTasks,
                        onToggleComplete = onToggleComplete,
                        onOpenTask = onOpenTask,
                        onReorderEntries = onReorderEntries,
                        onStartFocus = onStartFocus,
                        highlightOccurrenceId = highlightOccurrenceId,
                        todayEpochDay = today.toEpochDay(),
                    )
                }
            }
        }

        if (canAddTask) FloatingActionButton(
            onClick = onAddTask,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = Dimens.ScreenPadding, bottom = 24.dp)
                .size(56.dp),
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = Color.White,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_plus),
                contentDescription = "添加任务",
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * 删除任务确认（第三次改进 P7）：标题"删除任务"居中、无问号，下方一排红色"确认"与"取消"。
 * 确认才删除；重复任务原有的"只删除这一次 / 这以后"范围选择流程保持不变。
 */
@Composable
private fun DeleteTaskConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    CompactConfirmDialog(
        title = "删除任务",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
