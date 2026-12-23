package com.personal.timestation.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.timestation.R
import com.personal.timestation.core.focus.TimelineSlice
import com.personal.timestation.core.month.MonthCellItem
import com.personal.timestation.core.month.MonthCellOrder
import com.personal.timestation.data.holiday.HolidayRepository
import com.personal.timestation.data.local.CheckInEntity
import com.personal.timestation.data.repository.CheckInRepository
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.TaskRepository
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.components.SegmentedControl
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.autoTaskColor
import com.personal.timestation.ui.theme.taskTint
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val weekdayHeaders = listOf("一", "二", "三", "四", "五", "六", "日")
private val monthText = DateTimeFormatter.ofPattern("yyyy年M月")
private val dayTitleFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

/** 日期格固定高度：格内再多任务也不撑开网格（超出部分格内滑动）。 */

@Composable
fun CalendarRoute(
    repository: TaskRepository,
    holidayRepository: HolidayRepository? = null,
    focusRepository: FocusRepository? = null,
    checkInRepository: CheckInRepository? = null,
    viewModel: CalendarViewModel = viewModel(
        factory = CalendarViewModel.Factory(repository, holidayRepository, focusRepository, checkInRepository)
    ),
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val tasks by viewModel.monthTasks.collectAsStateWithLifecycle()
    val holidays by viewModel.holidays.collectAsStateWithLifecycle()
    val weekStart by viewModel.weekStart.collectAsStateWithLifecycle()
    val weekTasks by viewModel.weekTasks.collectAsStateWithLifecycle()
    val weekSlices by viewModel.weekTimeline.collectAsStateWithLifecycle()
    val weekCheckIns by viewModel.weekCheckIns.collectAsStateWithLifecycle()

    CalendarScreen(
        month = month,
        tasks = tasks,
        holidays = holidays,
        weekStart = weekStart,
        weekTasks = weekTasks,
        weekSlices = weekSlices,
        weekCheckIns = weekCheckIns,
        onPrevious = viewModel::previousMonth,
        onNext = viewModel::nextMonth,
        onPreviousWeek = viewModel::previousWeek,
        onNextWeek = viewModel::nextWeek,
    )
}

@Composable
fun CalendarScreen(
    month: YearMonth,
    tasks: List<TaskCard>,
    holidays: HolidayMonth = HolidayMonth(),
    weekStart: LocalDate = LocalDate.now(),
    weekTasks: List<TaskCard> = emptyList(),
    weekSlices: List<TimelineSlice> = emptyList(),
    weekCheckIns: List<CheckInEntity> = emptyList(),
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPreviousWeek: () -> Unit = {},
    onNextWeek: () -> Unit = {},
    today: LocalDate = LocalDate.now(),
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    // 点击日期格打开的当天任务弹层（UI-03）；关闭后停留在原月份原位置。
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    // 待办没有安排日期，不进入月历任何一格。
    val byDate = remember(tasks) {
        tasks
            .mapNotNull { card -> card.scheduledEpochDay?.let { LocalDate.ofEpochDay(it) to card } }
            .groupBy({ it.first }, { it.second })
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SegmentedControl(
                options = listOf("事件月览", "一周纵览"),
                selectedIndex = tabIndex,
                onSelect = { tabIndex = it },
                compact = true,
            )
        }
        Spacer(Modifier.height(8.dp))

        if (tabIndex == 0) {
            // 网格按可用高度均分：既不留底部空白，也不会把任务行压在格子外面。
            Column(modifier = Modifier.fillMaxSize()) {
                MonthNavRow(month = month, onPrevious = onPrevious, onNext = onNext)
                Spacer(Modifier.height(4.dp))
                MonthGrid(
                    month = month,
                    today = today,
                    byDate = byDate,
                    marks = holidays.marks,
                    onDayClick = { selectedDay = it },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.height(12.dp))
            }
        } else {
            // 时间轴自己滚：整页不再纵向滚动，避免两套手势抢同一次滑动。
            WeekTimelineCard(
                weekStart = weekStart,
                slices = weekSlices,
                tasks = weekTasks,
                checkIns = weekCheckIns,
                onPrevious = onPreviousWeek,
                onNext = onNextWeek,
                today = today,
                // 周视图铺满可用宽度（第三次改进 P5）；月视图与底部导航的边距保持不变。
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.height(10.dp))
        }
    }

    selectedDay?.let { day ->
        DayTasksSheet(
            date = day,
            tasks = (byDate[day].orEmpty()).sortedForMonth(today.toEpochDay()),
            todayEpochDay = today.toEpochDay(),
            onDismiss = { selectedDay = null },
        )
    }
}

/** 年月在左右箭头之间居中，两侧占位等宽；不再提供"今天"按钮。 */
@Composable
private fun MonthNavRow(month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPrevious),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 20.sp, color = Palette.Sub)
            }
        }
        Text(
            text = month.format(monthText),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Text("›", fontSize = 20.sp, color = Palette.Sub)
            }
        }
    }
}

/**
 * 月历铺满可用宽度：不再套两层卡片，七列等宽、列间距为 0，
 * 每行之间只用一条细线分隔。任务容量按实际可用高度动态计算（第二次改进 P8）。
 */
@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    byDate: Map<LocalDate, List<TaskCard>>,
    marks: Map<Long, HolidayMark>,
    onDayClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstDay = month.atDay(1)
    val leading = firstDay.dayOfWeek.value - 1
    val gridStart = firstDay.minusDays(leading.toLong())
    // 行数按当月实际需要（5 或 6 行），不硬留空白行。
    val rows = ((leading + month.lengthOfMonth()) + 6) / 7
    val todayEpochDay = today.toEpochDay()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // 高度预算：星期表头 + 行分隔线之后，均分给各周行。
        val headerHeight = 24.dp
        val dividerTotal = (rows - 1).coerceAtLeast(0).dp
        val usable = maxHeight - headerHeight - dividerTotal
        val rowHeight = usable / rows

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp)) {
                weekdayHeaders.forEach { label ->
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        color = Palette.Sub,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            repeat(rows) { rowIndex ->
                if (rowIndex > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Palette.Divider.copy(alpha = 0.75f))
                    )
                }
                Row(modifier = Modifier.fillMaxWidth().height(rowHeight)) {
                    repeat(7) { colIndex ->
                        val date = gridStart.plusDays((rowIndex * 7 + colIndex).toLong())
                        val epochDay = date.toEpochDay()
                        MonthCell(
                            date = date,
                            inMonth = date.month == month.month,
                            isToday = date == today,
                            tasks = byDate[date].orEmpty().sortedForMonth(todayEpochDay),
                            todayEpochDay = todayEpochDay,
                            mark = marks[epochDay],
                            onClick = { onDayClick(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 月历格内顺序（PRD 8.2）：逾期红在前，未逾期未完成按用户顺序，已完成最后。
 * 同一格里的任务安排日相同，因此逾期与否只由"是否已勾选 + 今天"决定。
 */
private fun List<TaskCard>.sortedForMonth(todayEpochDay: Long): List<TaskCard> {
    val order = MonthCellOrder.sorted(
        map { MonthCellItem(it.occurrenceId, it.completed, it.scheduledEpochDay ?: 0L, it.sortOrder, it.title) },
        todayEpochDay,
    )
    val byId = associateBy { it.occurrenceId }
    return order.mapNotNull { byId[it.occurrenceId] }
}

/** 任务条与“+N”行的固定高度，用于容量计算；内容在条内垂直居中。 */
private val MonthChipHeight = 15.dp
private val OverflowRowHeight = 13.dp

@Composable
private fun MonthCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    tasks: List<TaskCard>,
    todayEpochDay: Long,
    mark: HolidayMark? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick)
            .padding(horizontal = 1.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(20.dp)) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    style = androidx.compose.ui.text.TextStyle(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                    ),
                    fontWeight = if (isToday) FontWeight.Medium else FontWeight.Normal,
                    color = when {
                        isToday -> Color.White
                        !inMonth -> Palette.Sub.copy(alpha = 0.45f)
                        mark?.isWorkday == false -> Palette.Overdue
                        else -> Palette.Ink
                    },
                )
            }
            if (mark != null && inMonth) {
                Text(
                    // 格子太窄，只用"休/班"标记；节日名不再单独占行。
                    text = if (mark.isWorkday) "班" else "休",
                    fontSize = 7.5.sp,
                    color = if (mark.isWorkday) Palette.Sub else Palette.Overdue,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
        Spacer(Modifier.height(1.dp))
        // 容量按实际可用高度计算：全部装得下就全显示；装不下时末行预留“+N”，
        // 任务行与计数行不重叠、不裁半行（第二次改进 P8）。
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val capacity = (maxHeight / MonthChipHeight).toInt().coerceAtLeast(1)
            val overflowing = tasks.size > capacity
            val shown = if (overflowing) capacity - 1 else tasks.size
            Column(modifier = Modifier.fillMaxWidth()) {
                tasks.take(shown).forEachIndexed { index, card ->
                    val accent = card.colorArgb?.let { Color(it) } ?: autoTaskColor(index)
                    MonthTaskChip(
                        card = card,
                        accent = accent,
                        overdue = !card.completed && (card.scheduledEpochDay ?: Long.MAX_VALUE) < todayEpochDay,
                        dimmed = !inMonth,
                    )
                }
                if (overflowing) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(OverflowRowHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "+${tasks.size - shown}",
                            fontSize = 8.5.sp,
                            // 必须显式收紧行高：继承默认样式的行高会让绘制盒超出
                            // 13dp 容器，真机上“+N”下半截被裁掉（M11 修）。
                            lineHeight = 10.sp,
                            color = if (inMonth) Palette.Sub else Palette.Sub.copy(alpha = 0.5f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthTaskChip(card: TaskCard, accent: Color, overdue: Boolean, dimmed: Boolean) {
    val background = when {
        card.completed -> Palette.CompletedGreen.copy(alpha = 0.16f)
        overdue -> Palette.Overdue.copy(alpha = 0.14f)
        else -> taskTint(accent)
    }
    val textColor = when {
        card.completed -> Palette.CompletedGreen
        overdue -> Palette.Overdue
        else -> Palette.Ink
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(MonthChipHeight)
            // 左右各留 1.5dp：相邻两天的任务条不会连成一条，看得出分属哪一格。
            .padding(vertical = 1.dp, horizontal = 1.5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (dimmed) background.copy(alpha = 0.5f) else background)
            .padding(horizontal = 1.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = card.title,
            fontSize = 9.sp,
            lineHeight = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            // 列宽固定：先按 9sp 排，排不下再逐级缩小，尽量多显示标题字数。
            autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 9.sp),
            color = if (dimmed) textColor.copy(alpha = 0.6f) else textColor,
        )
    }
}

/**
 * 点击日期格后的当天任务弹层（UI-03）：居中日期标题，任务按
 * 逾期未完成（红，置顶）→ 未逾期未完成（任务色）→ 已完成（绿，置底）排列，
 * 列出当天全部任务；内容多时列表内纵向滚动，不再使用月格的“+N”截断。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayTasksSheet(
    date: LocalDate,
    tasks: List<TaskCard>,
    todayEpochDay: Long,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = Dimens.RadiusSheet, topEnd = Dimens.RadiusSheet),
    ) {
        DayTasksSheetContent(date = date, tasks = tasks, todayEpochDay = todayEpochDay)
    }
}

/** 弹层内容独立出来，便于在无真机时按同一套代码渲染截图。 */
@Composable
internal fun DayTasksSheetContent(
    date: LocalDate,
    tasks: List<TaskCard>,
    todayEpochDay: Long,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Dimens.ScreenPadding),
    ) {
        Text(
            text = date.format(dayTitleFormatter),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 12.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tasks.forEach { card ->
                val overdue = !card.completed &&
                    (card.scheduledEpochDay ?: Long.MAX_VALUE) < todayEpochDay
                val background = when {
                    card.completed -> Palette.CompletedGreen.copy(alpha = 0.14f)
                    overdue -> Palette.Overdue.copy(alpha = 0.12f)
                    else -> card.colorArgb?.let { taskTint(Color(it)) } ?: Palette.Background
                }
                val textColor = when {
                    card.completed -> Palette.CompletedGreen
                    overdue -> Palette.Overdue
                    else -> Palette.Ink
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(background)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (card.completed) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Palette.CompletedGreen),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .border(1.6.dp, textColor.copy(alpha = 0.7f), CircleShape)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = card.title,
                        fontSize = 14.sp,
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
