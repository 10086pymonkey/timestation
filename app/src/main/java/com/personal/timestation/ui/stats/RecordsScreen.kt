package com.personal.timestation.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.personal.timestation.R
import com.personal.timestation.core.stats.EventGroupMode
import com.personal.timestation.core.stats.EventSort
import com.personal.timestation.core.stats.EventSortField
import com.personal.timestation.core.stats.StatisticsRange
import com.personal.timestation.ui.components.StatisticsIconButton
import com.personal.timestation.ui.components.StatisticsIconTouchSize
import com.personal.timestation.ui.components.StatisticsRangePicker
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.timestation.core.stats.EventGroup
import com.personal.timestation.ui.components.AppCard
import com.personal.timestation.ui.components.EmptyState
import com.personal.timestation.ui.components.SegmentedControl
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.autoTaskColor
import com.personal.timestation.ui.theme.Palette
import java.time.YearMonth

/**
 * 更多记录：时长统计 / 事件统计 / 热力图 三个页签，默认时长统计（PRD 11.2）。
 * 本文件只负责页签骨架与事件统计；图表数据在 [RecordsViewModel]。
 */
@Composable
fun RecordsRoute(
    onBack: () -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenTag: (String?) -> Unit,
    factory: RecordsViewModel.Factory,
    viewModel: RecordsViewModel = viewModel(factory = factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshEvents() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(Dimens.GapSm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 20.sp, color = Palette.Sub)
            }
            Spacer(Modifier.width(Dimens.GapMd))
            Text("更多记录", style = MaterialTheme.typography.titleLarge, color = Palette.Ink)
        }
        Spacer(Modifier.height(Dimens.GapMd))
        SegmentedControl(
            options = listOf("时长统计", "事件统计", "热力图"),
            selectedIndex = tab,
            onSelect = { tab = it },
        )
        if (tab != 1) Spacer(Modifier.height(Dimens.GapMd))
        when (tab) {
            1 -> EventStatsTab(
                state = state,
                onOpenTask = onOpenTask,
                onOpenTag = onOpenTag,
                onSort = viewModel::setEventSort,
                onRangeChange = viewModel::setEventRange,
            )
            else -> when {
                !state.chartsReady -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                tab == 0 -> DurationStatsTab(state, viewModel)
                else -> HeatmapTab(state, viewModel)
            }
        }
        Spacer(Modifier.height(Dimens.GapXl))
    }
}

// ---------------- 时长统计 ----------------

@Composable
fun DurationStatsTab(state: RecordsUiState, viewModel: RecordsViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        DurationCharts(
            state.distMonth, state.statsMonth, state.year,
            state.distBuckets, state.distDays, state.monthDaily, state.yearMonthly,
            viewModel::previousDistMonth, viewModel::nextDistMonth,
            viewModel::previousStatsMonth, viewModel::nextStatsMonth,
            viewModel::previousYear, viewModel::nextYear,
        )
        Spacer(Modifier.height(Dimens.GapXl))
    }
}

@Composable
internal fun DurationCharts(
    distMonth: java.time.YearMonth,
    statsMonth: java.time.YearMonth,
    year: Int,
    distBuckets: LongArray,
    distDays: Int,
    monthDaily: List<LinePoint>,
    yearMonthly: List<LinePoint>,
    previousDistMonth: () -> Unit,
    nextDistMonth: () -> Unit,
    previousStatsMonth: () -> Unit,
    nextStatsMonth: () -> Unit,
    previousYear: () -> Unit,
    nextYear: () -> Unit,
) {
    DistributionCard(
        title = "月度专注时段分布",
        date = formatMonth(distMonth),
        buckets = distBuckets,
        days = distDays,
        emptyText = "这个月还没有专注记录",
        onPrevious = previousDistMonth,
        onNext = nextDistMonth,
    )
    Spacer(Modifier.height(Dimens.GapMd))

    AppCard(contentPadding = FocusChartPadding) {
        FocusChartHeader(
            title = "月度专注统计",
            label = formatMonth(statsMonth),
            onPrevious = previousStatsMonth,
            onNext = nextStatsMonth,
        )
        if (monthDaily.all { it.millis == 0L }) {
            ChartEmpty("这个月还没有专注记录")
        } else {
            WindowLineChart(
                points = monthDaily,
                visibleCount = 7,
                yearly = false,
                showPointLabels = true,
            )
        }
    }
    Spacer(Modifier.height(Dimens.GapMd))

    AppCard(contentPadding = FocusChartPadding) {
        FocusChartHeader(
            title = "年度专注统计",
            label = formatYear(year),
            onPrevious = previousYear,
            onNext = nextYear,
        )
        if (yearMonthly.all { it.millis == 0L }) {
            ChartEmpty("这一年还没有专注记录")
        } else {
            WindowLineChart(
                points = yearMonthly,
                visibleCount = 6,
                yearly = true,
                showPointLabels = true,
            )
        }
    }
}

// ---------------- 事件统计 ----------------

@Composable
fun EventStatsTab(
    state: RecordsUiState,
    onOpenTask: (String) -> Unit,
    onOpenTag: (String?) -> Unit,
    onSort: (EventSort) -> Unit,
    onRangeChange: (StatisticsRange) -> Unit = {},
) {
    var showSortSheet by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        EventToolbar(
            range = state.eventRange,
            groupByTag = state.eventSort.groupByTag,
            sortOpen = showSortSheet,
            onRangeChange = onRangeChange,
            onToggleGrouping = {
                val mode = if (state.eventSort.groupByTag) EventGroupMode.NONE else EventGroupMode.TAG
                onSort(state.eventSort.copy(groupMode = mode))
            },
            onSort = { showSortSheet = true },
        )

        if (state.eventGroups.all { it.items.isEmpty() }) {
            AppCard { EmptyState(title = "还没有任务记录") }
        } else {
            AppCard {
                val grouped = state.eventSort.groupByTag
                val colors = state.eventRows.associate { it.item.taskId to it.colorArgb }
                Row(Modifier.fillMaxWidth().padding(horizontal = if (grouped) 8.dp else 0.dp).padding(bottom = 6.dp)) {
                    Text("事件", style = MaterialTheme.typography.labelMedium, color = Palette.Sub, modifier = Modifier.weight(1.6f))
                    Text("累计天数", style = MaterialTheme.typography.labelMedium, color = Palette.Sub, textAlign = TextAlign.Center, modifier = Modifier.weight(0.9f))
                    Text("专注时长", style = MaterialTheme.typography.labelMedium, color = Palette.Sub, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
                state.eventGroups.forEachIndexed { groupIndex, group ->
                    val rows: @Composable () -> Unit = {
                        group.items.forEachIndexed { index, item ->
                            if (grouped && index > 0) {
                                HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = Palette.Divider)
                            }
                            EventRow(
                                title = item.title,
                                isDeleted = item.isDeleted,
                                days = item.days,
                                millis = item.millis,
                                colorArgb = colors[item.taskId]?.let(::Color) ?: autoTaskColor(index),
                                onClick = { onOpenTask(item.taskId) },
                                grouped = grouped,
                            )
                        }
                    }
                    if (grouped) {
                        if (groupIndex > 0) Spacer(Modifier.height(8.dp))
                        val shape = RoundedCornerShape(8.dp)
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(shape)
                                .border(1.dp, Palette.Divider, shape),
                        ) {
                            TagGroupHeader(group = group, onClick = { onOpenTag(group.groupId) })
                            rows()
                        }
                    } else {
                        rows()
                    }
                }
            }
        }
        Spacer(Modifier.height(Dimens.GapXl))
    }

    if (showSortSheet) {
        SortSheet(
            sort = state.eventSort,
            onSort = onSort,
            onDismiss = { showSortSheet = false },
        )
    }
}

@Composable
private fun EventToolbar(
    range: StatisticsRange,
    groupByTag: Boolean,
    sortOpen: Boolean,
    onRangeChange: (StatisticsRange) -> Unit,
    onToggleGrouping: () -> Unit,
    onSort: () -> Unit,
) {
    val label = range.label
    val style = MaterialTheme.typography.labelSmall
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labelWidth = label?.let { rememberTextMeasurer().measure(it, style, maxLines = 1).size.width }
        val controlsWidth = StatisticsIconTouchSize * 3 + Dimens.GapSm
        val extraRow = labelWidth != null && with(LocalDensity.current) { labelWidth.toDp() } + controlsWidth > maxWidth
        Column {
            if (label != null && extraRow) {
                Text(
                    label, style = style, color = Palette.Sub,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (label != null && !extraRow) {
                    Text(label, style = style, color = Palette.Sub, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Dimens.GapSm))
                }
                StatisticsIconButton(
                    R.drawable.ic_tag,
                    "按标签分类",
                    checked = groupByTag,
                    onClick = onToggleGrouping,
                )
                StatisticsIconButton(R.drawable.ic_sort, "分类与排序", active = sortOpen, onClick = onSort)
                StatisticsRangePicker(range, onRangeChange, filled = true)
            }
        }
    }
}

@Composable
private fun TagGroupHeader(group: EventGroup, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.Divider.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            group.title,
            style = MaterialTheme.typography.titleSmall,
            color = Palette.Ink,
            modifier = Modifier.weight(1f),
        )
        Text(
            formatDurationCompact(group.subtotalMillis),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text("  ›", fontSize = 12.sp, color = Palette.Sub)
    }
}

@Composable
private fun EventRow(
    title: String,
    isDeleted: Boolean,
    days: Int,
    millis: Long,
    colorArgb: Color?,
    onClick: () -> Unit,
    grouped: Boolean,
) {
    // 第二次改进 P15：删除“非计时任务”小字，名称、天数、时长在一条视觉中线上。
    val displayTitle = if (isDeleted) {
        title.removeSuffix("（已删除任务）").removeSuffix("（已删除）") + "（已删除）"
    } else title
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (grouped) 8.dp else 0.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1.6f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(colorArgb ?: Palette.Aqua))
            Spacer(Modifier.width(8.dp))
            Text(
                displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isDeleted) Palette.Overdue else Palette.Ink,
                maxLines = if (isDeleted) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            if (days > 0) "$days 天" else "—",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.Sub,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(0.9f),
        )
        Text(
            formatDurationCompact(millis),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Ink,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SortSheet(
    sort: EventSort,
    onSort: (EventSort) -> Unit,
    onDismiss: () -> Unit,
) {
    com.personal.timestation.ui.components.AppSheet(
        title = null,
        onDismiss = onDismiss,
    ) {
        val primary = MaterialTheme.colorScheme.primary
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "排序方式",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Palette.Ink,
                modifier = Modifier.weight(1f),
            )
            val switchLabel = if (sort.ascending) "切换为降序" else "切换为升序"
            Box(
                modifier = Modifier.heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(Dimens.RadiusChip))
                    .clickable(onClickLabel = switchLabel, role = Role.Button) {
                        onSort(sort.copy(ascending = !sort.ascending))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.background(primary.copy(alpha = 0.10f), RoundedCornerShape(Dimens.RadiusChip))
                        .padding(horizontal = Dimens.GapSm, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.GapXs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_down),
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(16.dp).rotate(if (sort.ascending) 180f else 0f),
                    )
                    Text(
                        if (sort.ascending) "升序" else "降序",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = primary,
                    )
                }
            }
        }
        SegmentedControl(
            options = listOf("累计天数", "专注时长", "任务标题"),
            selectedIndex = sort.field.ordinal,
            onSelect = { onSort(sort.copy(field = EventSortField.entries[it])) },
            containerColor = Palette.Background,
        )
    }
}

@Composable
private fun SwitchLike(checked: Boolean, onChecked: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) MaterialTheme.colorScheme.primary else Palette.Divider)
            .clickable { onChecked(!checked) },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier
                .padding(horizontal = 3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.White)
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
        )
    }
}

// ---------------- 热力图 ----------------

@Composable
fun HeatmapTab(state: RecordsUiState, viewModel: RecordsViewModel) {
    var yearly by rememberSaveable { mutableStateOf(false) }
    var showMillis by rememberSaveable { mutableStateOf(false) }
    var selectedDay by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SegmentedControl(
                    options = listOf("月度", "年度"),
                    selectedIndex = if (yearly) 1 else 0,
                    onSelect = { yearly = it == 1 },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Dimens.GapMd))
                Text(
                    if (showMillis) "显示时长" else "显示时长",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.Sub,
                )
                SwitchLike(checked = showMillis, onChecked = { showMillis = it })
            }
            Spacer(Modifier.height(Dimens.GapMd))
            ChartNavHeader(
                title = "",
                label = if (yearly) formatYear(state.year) else formatMonth(state.month),
                onPrevious = { if (yearly) viewModel.previousYear() else viewModel.previousMonth() },
                onNext = { if (yearly) viewModel.nextYear() else viewModel.nextMonth() },
            )
            if (yearly) {
                YearHeatmap(
                    heat = state.yearHeat,
                    year = state.year,
                    showMillis = showMillis,
                    selectedDay = selectedDay,
                    onSelect = { selectedDay = it },
                )
            } else {
                MonthHeatmap(
                    heat = state.monthHeat,
                    month = state.month,
                    showMillis = showMillis,
                    selectedDay = selectedDay,
                    onSelect = { selectedDay = it },
                )
            }
            selectedDay?.let { epochDay ->
                val millis = if (yearly) state.yearHeat[epochDay] ?: 0L else state.monthHeat[epochDay] ?: 0L
                Spacer(Modifier.height(Dimens.GapSm))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.RadiusChip))
                        .background(Palette.Divider.copy(alpha = 0.35f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        com.personal.timestation.ui.stats.formatDay(java.time.LocalDate.ofEpochDay(epochDay)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        formatDurationCompact(millis),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (millis > 0) MaterialTheme.colorScheme.primary else Palette.Sub,
                    )
                }
            }
        }
        Spacer(Modifier.height(Dimens.GapXl))
    }
}

@Composable
private fun heatColors(): List<Color> {
    val primary = MaterialTheme.colorScheme.primary
    return listOf(0.06f, 0.20f, 0.40f, 0.65f, 0.90f).map { primary.copy(alpha = it) }
}

/** 热力图时长文案（第三次改进 P12）：一位小数小时，四舍五入；不足 0.1h 用 `<0.1h`。 */
private fun heatDurationLabel(millis: Long): String {
    if (millis <= 0L) return ""
    val hours = millis / 3_600_000.0
    return if (hours < 0.1) "<0.1h" else String.format("%.1fh", hours)
}

/**
 * 月度热力图。
 * 关闭"显示时长"：沿用原设计，日期在色块内居中。
 * 开启"显示时长"：时长在色块内居中，日期移到色块正下方并对齐中轴；
 * 零记录格内部留空、日期仍显示；每行高度按"色块 + 小间距 + 日期"重新计算，不遮住下一行。
 */
@Composable
private fun MonthHeatmap(
    heat: Map<Long, Long>,
    month: YearMonth,
    showMillis: Boolean,
    selectedDay: Long?,
    onSelect: (Long?) -> Unit,
) {
    val today = java.time.LocalDate.now().toEpochDay()
    val max = heat.values.maxOrNull() ?: 0L
    val colors = heatColors()
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value - 1
    val gridStart = first.minusDays(leading.toLong())
    val rows = ((leading + month.lengthOfMonth()) + 6) / 7
    Column {
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                Text(it, fontSize = 10.sp, color = Palette.Sub, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(4.dp))
        repeat(rows) { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                repeat(7) { col ->
                    val date = gridStart.plusDays((row * 7 + col).toLong())
                    val inMonth = date.month == month.month
                    val epochDay = date.toEpochDay()
                    val millis = heat[epochDay] ?: 0L
                    val level = com.personal.timestation.core.stats.HeatmapScale.level(millis, max)
                    val background = when {
                        !inMonth -> Color.Transparent
                        epochDay > today -> Palette.Divider.copy(alpha = 0.25f)
                        level == 0 -> Palette.Divider.copy(alpha = 0.35f)
                        else -> colors[level]
                    }
                    // 深色格用浅字，浅色格用深字，保证时长可辨认且不改变色阶含义。
                    val onDark = inMonth && epochDay <= today && level >= 3
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 1.5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (showMillis) 34.dp else 40.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(background)
                                .clickable { onSelect(if (epochDay == selectedDay) null else epochDay) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!showMillis) {
                                if (inMonth) {
                                    Text(
                                        date.dayOfMonth.toString(),
                                        fontSize = 9.sp,
                                        color = Palette.Ink,
                                    )
                                }
                            } else if (inMonth) {
                                val label = heatDurationLabel(millis)
                                if (label.isNotEmpty()) {
                                    Text(
                                        label,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        color = if (onDark) Color.White else Palette.Ink,
                                    )
                                }
                            }
                        }
                        if (showMillis && inMonth) {
                            // 日期直接排在色块下方：不套固定高度容器，避免文字被上下裁切。
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                color = if (epochDay == selectedDay) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Palette.Ink
                                },
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 年度热力图：全年共用一组周一开头的星期标题，跨月同周继续同一行（UI-12）。
 * 开启"显示时长"时与月度同一规则：格内显示时长、日期下移，原有月份标识与滚动结构不变。
 */
@Composable
private fun YearHeatmap(
    heat: Map<Long, Long>,
    year: Int,
    showMillis: Boolean,
    selectedDay: Long?,
    onSelect: (Long?) -> Unit,
) {
    val today = java.time.LocalDate.now().toEpochDay()
    val max = heat.values.maxOrNull() ?: 0L
    val colors = heatColors()
    val yearStart = java.time.LocalDate.of(year, 1, 1)
    // 周一开头：把 1 月 1 日回退到所在周的周一。
    val gridStart = yearStart.minusDays(yearStart.dayOfWeek.value - 1L)
    val yearEnd = java.time.LocalDate.of(year, 12, 31)
    val totalDays = java.time.temporal.ChronoUnit.DAYS.between(gridStart, yearEnd).toInt() + 1
    val rows = (totalDays + 6) / 7
    val monthLabelWidth = 26.dp

    Column {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(monthLabelWidth))
            listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                Text(it, fontSize = 10.sp, color = Palette.Sub, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(4.dp))
        repeat(rows) { row ->
            val rowStart = gridStart.plusDays((row * 7).toLong())
            // 月份只标在包含某月 1 日的那一行；月份栏宽度固定，网格不因空标签跳动。
            val rowMonth = (0..6).firstNotNullOfOrNull { offset ->
                val d = rowStart.plusDays(offset.toLong())
                if (d.year == year && d.dayOfMonth == 1) d.monthValue else null
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = rowMonth?.let { "${it}月" } ?: "",
                    fontSize = 9.sp,
                    color = Palette.Sub,
                    modifier = Modifier.width(monthLabelWidth),
                )
                repeat(7) { col ->
                    val date = rowStart.plusDays(col.toLong())
                    val inYear = date.year == year
                    val epochDay = date.toEpochDay()
                    val millis = heat[epochDay] ?: 0L
                    val level = com.personal.timestation.core.stats.HeatmapScale.level(millis, max)
                    val background = when {
                        !inYear -> Color.Transparent
                        epochDay > today -> Palette.Divider.copy(alpha = 0.25f)
                        level == 0 -> Palette.Divider.copy(alpha = 0.35f)
                        else -> colors[level]
                    }
                    val onDark = inYear && epochDay <= today && level >= 3
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 1.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (showMillis) 26.dp else 30.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(background)
                                .clickable(enabled = inYear) {
                                    onSelect(if (epochDay == selectedDay) null else epochDay)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!showMillis) {
                                if (inYear) {
                                    Text(
                                        date.dayOfMonth.toString(),
                                        fontSize = 8.sp,
                                        color = if (epochDay == selectedDay) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Palette.Ink
                                        },
                                        fontWeight = if (epochDay == selectedDay) FontWeight.Medium else FontWeight.Normal,
                                    )
                                }
                            } else if (inYear) {
                                val label = heatDurationLabel(millis)
                                if (label.isNotEmpty()) {
                                    Text(
                                        label,
                                        fontSize = 8.5.sp,
                                        maxLines = 1,
                                        color = if (onDark) Color.White else Palette.Ink,
                                    )
                                }
                            }
                        }
                        if (showMillis && inYear) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                fontSize = 7.5.sp,
                                lineHeight = 9.sp,
                                color = if (epochDay == selectedDay) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Palette.Ink
                                },
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------- 公共 ----------------

@Composable
fun ChartNavHeader(title: String, label: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    // 标题独立居中一行；下方日期与箭头保持居中（第二次改进 P13/P14）。
    if (title.isNotBlank()) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Dimens.GapSm))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onPrevious),
            contentAlignment = Alignment.Center,
        ) { Text("‹", fontSize = 16.sp, color = Palette.Sub) }
        Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.Ink)
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onNext),
            contentAlignment = Alignment.Center,
        ) { Text("›", fontSize = 16.sp, color = Palette.Sub) }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
internal fun ChartEmpty(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = Palette.Sub)
    }
}
