package com.personal.timestation.ui.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.timestation.core.stats.StatisticsRange
import com.personal.timestation.ui.components.StatisticsRangePicker
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.SettingsRepository
import com.personal.timestation.data.repository.StatsRepository
import com.personal.timestation.ui.components.AppCard
import com.personal.timestation.ui.components.CompactSegmentedControl
import com.personal.timestation.ui.components.EmptyState
import com.personal.timestation.ui.components.FitText
import com.personal.timestation.ui.components.StatisticsDatesSheet
import com.personal.timestation.ui.stats.DonutEntry
import com.personal.timestation.ui.stats.DistributionCard
import com.personal.timestation.ui.stats.FocusChartTitle
import com.personal.timestation.ui.stats.SolidPieChart
import com.personal.timestation.ui.stats.formatDuration
import com.personal.timestation.ui.stats.formatDurationCompact
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.autoTaskColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private val pieColors = Palette.AutoTaskColors

@Composable
fun ReviewRoute(
    focusRepository: FocusRepository,
    statsRepository: StatsRepository,
    settingsRepository: SettingsRepository,
    onOpenRecords: () -> Unit = {},
    viewModel: ReviewViewModel = viewModel(
        factory = ReviewViewModel.Factory(focusRepository, statsRepository, settingsRepository)
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAll()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    ReviewScreen(
        state = state,
        onPreviousDay = viewModel::previousDay,
        onNextDay = viewModel::nextDay,
        onPieRange = viewModel::setPieRange,
        onPieByTag = viewModel::setPieByTag,
        onPiePrevious = viewModel::piePrevious,
        onPieNext = viewModel::pieNext,
        onCustomRange = viewModel::setCustomRange,
        onCumulativeRange = viewModel::setCumulativeRange,
        onPreviousWeek = viewModel::previousWeek,
        onNextWeek = viewModel::nextWeek,
        onOpenRecords = onOpenRecords,
    )
}

/**
 * 复盘首页（UI-04 v3）：内容纵向滚动，底部导航固定；
 * 时段卡片"标题左对齐 + 日期与箭头同行右侧"，绘图区保持正常高度。
 */
@Composable
fun ReviewScreen(
    state: ReviewUiState,
    onPreviousDay: () -> Unit = {},
    onNextDay: () -> Unit = {},
    onPieRange: (PieRange) -> Unit = {},
    onPieByTag: (Boolean) -> Unit = {},
    onPiePrevious: () -> Unit = {},
    onPieNext: () -> Unit = {},
    onCustomRange: (LocalDate, LocalDate) -> Unit = { _, _ -> },
    onCumulativeRange: (StatisticsRange) -> Unit = {},
    onPreviousWeek: () -> Unit = {},
    onNextWeek: () -> Unit = {},
    onOpenRecords: () -> Unit = {},
    /** 截图/测试可传入外部滚动状态，检查滚动到底后的布局。 */
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f)) {
                Text(
                    text = "专注记录",
                    modifier = Modifier.alignByBaseline(),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Palette.Ink,
                    maxLines = 1,
                    softWrap = false,
                )
                state.cumulativeRange.label?.let { label ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = label,
                        color = Palette.Sub,
                        modifier = Modifier.weight(1f).alignByBaseline(),
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 1.sp, maxFontSize = 10.sp, stepSize = 0.25.sp),
                    )
                }
            }
            StatisticsRangePicker(state.cumulativeRange, onCumulativeRange)
        }
        Spacer(Modifier.height(12.dp))

        CumulativeMetrics(state)
        Spacer(Modifier.height(12.dp))

        SelectedDayCard(
            date = state.selectedDate,
            count = state.selectedCount,
            millis = state.selectedMillis,
            onPrevious = onPreviousDay,
            onNext = onNextDay,
        )
        Spacer(Modifier.height(12.dp))

        PieCard(
            state = state,
            onRange = onPieRange,
            onByTag = onPieByTag,
            onPrevious = onPiePrevious,
            onNext = onPieNext,
            onCustomRange = onCustomRange,
        )
        Spacer(Modifier.height(12.dp))

        WeekDistributionCard(
            state = state,
            onPrevious = onPreviousWeek,
            onNext = onNextWeek,
        )
        // "更多记录"是独立卡片：与时段图之间保留页面背景间距。
        Spacer(Modifier.height(14.dp))
        MoreRecordsCard(onOpen = onOpenRecords)
        Spacer(Modifier.height(Dimens.GapXl))
    }


}

/** 今日专注：日期标题行居中，下面"次数／时长"两栏等宽，标签和数值分别居中。 */
@Composable
private fun SelectedDayCard(
    date: LocalDate,
    count: Int,
    millis: Long,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    AppCard(
        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.07f),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onPrevious),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 19.sp, color = Palette.Sub)
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "今日专注",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Palette.Ink,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = date.format(dayFormatter),
                    fontSize = 15.sp,
                    color = Palette.Ink,
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Text("›", fontSize = 19.sp, color = Palette.Sub)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("次数", fontSize = 12.sp, color = Palette.Sub)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "$count",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Ink,
                )
            }
            Box(
                Modifier
                    .width(1.dp)
                    .height(34.dp)
                    .background(Palette.Divider)
            )
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("时长", fontSize = 12.sp, color = Palette.Sub)
                Spacer(Modifier.height(3.dp))
                FitText(
                    text = formatDuration(millis),
                    maxFontSize = 20.sp,
                    color = Palette.Ink,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PieCard(
    state: ReviewUiState,
    onRange: (PieRange) -> Unit,
    onByTag: (Boolean) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onCustomRange: (LocalDate, LocalDate) -> Unit,
) {
    var pickingCustom by remember { mutableStateOf(false) }
    AppCard {
        // 第三次改进 P9：标题独占一行居中；周期按钮缩小并整体居中；三者的上下间距收紧。
        FocusChartTitle("专注时长饼图")
        Spacer(Modifier.height(8.dp))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CompactSegmentedControl(
                options = PieRange.entries.map { it.label },
                selectedIndex = state.pieRange.ordinal,
                onSelect = { index ->
                    if (PieRange.entries[index] == PieRange.CUSTOM) {
                        pickingCustom = true
                    } else {
                        onRange(PieRange.entries[index])
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        // 自定义不显示箭头，日期范围仍居中，不留偏置空槽。
        if (state.pieRange == PieRange.CUSTOM) {
            Text(
                text = state.pieRangeText,
                fontSize = 12.5.sp,
                color = Palette.Ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onPrevious),
                    contentAlignment = Alignment.Center,
                ) { Text("‹", fontSize = 17.sp, color = Palette.Sub) }
                Text(
                    text = state.pieRangeText,
                    fontSize = 12.5.sp,
                    color = Palette.Ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onNext),
                    contentAlignment = Alignment.Center,
                ) { Text("›", fontSize = 17.sp, color = Palette.Sub) }
            }
        }
        Spacer(Modifier.height(10.dp))

        val source = if (state.pieByTag) state.pieTagEntries else state.pieEntries
        if (source.isEmpty()) {
            Box(Modifier.fillMaxWidth()) {
                EmptyState(title = "还没有专注记录")
                if (state.pieEntries.isNotEmpty() || state.pieTagEntries.isNotEmpty()) {
                    PieGroupingSwitch(state.pieByTag, onByTag, Modifier.align(Alignment.BottomEnd))
                }
            }
        } else {
            val entries = source.mapIndexed { index, entry ->
                DonutEntry(
                    label = entry.title,
                    millis = entry.millis,
                    color = entry.colorArgb?.let { Color(it) } ?: pieColors[index % pieColors.size],
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    SolidPieChart(
                        entries = entries,
                        modifier = Modifier.align(Alignment.Center).size((maxWidth - 104.dp).coerceIn(0.dp, 168.dp)),
                    )
                    PieGroupingSwitch(state.pieByTag, onByTag, Modifier.align(Alignment.BottomEnd))
                }
                Text(
                    text = "总时长：${formatDuration(state.pieTotalMillis)}",
                    modifier = Modifier.padding(top = 16.dp, bottom = 14.dp),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Ink,
                    textAlign = TextAlign.Center,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entries.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { entry ->
                                PieLegendItem(entry, state.pieTotalMillis, Modifier.weight(1f))
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (pickingCustom) {
        StatisticsDatesSheet(
            initialStart = state.customStart,
            initialEnd = state.customEnd,
            onSelect = { start, end ->
                pickingCustom = false
                onCustomRange(start, end)
            },
            onDismiss = { pickingCustom = false },
        )
    }
}

@Composable
private fun PieGroupingSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            uncheckedThumbColor = Palette.Sub,
            uncheckedTrackColor = Palette.Divider,
            uncheckedBorderColor = Palette.Divider,
        ),
        modifier = modifier
            .semantics { contentDescription = "按标签统计专注时长" }
            .scale(0.76f),
    )
}

@Composable
private fun PieLegendItem(entry: DonutEntry, totalMillis: Long, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.padding(top = 4.dp).size(8.dp).clip(CircleShape).background(entry.color))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    entry.label, Modifier.weight(1f), color = Palette.Ink, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp,
                )
                Spacer(Modifier.width(4.dp))
                val percent = if (totalMillis > 0) entry.millis * 100.0 / totalMillis else 0.0
                Text(
                    String.format(Locale.ROOT, "%.1f%%", percent), color = Palette.Sub,
                    fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1,
                )
            }
            Text(formatDuration(entry.millis), color = Palette.Sub, fontSize = 10.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun WeekDistributionCard(
    state: ReviewUiState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val longDate = "${state.weekStart.year}.${state.weekStart.monthValue}.${state.weekStart.dayOfMonth}" +
        "—${state.weekEnd.monthValue}.${state.weekEnd.dayOfMonth}"
    val shortDate = "${state.weekStart.monthValue}.${state.weekStart.dayOfMonth}" +
        "—${state.weekEnd.monthValue}.${state.weekEnd.dayOfMonth}"

    DistributionCard(
        title = "一周专注时段分布",
        date = if (LocalDensity.current.fontScale > 1.15f) shortDate else longDate,
        buckets = state.weekBuckets,
        days = state.weekDays,
        emptyText = "这周还没有专注记录",
        onPrevious = onPrevious,
        onNext = onNext,
    )
}

/** 更多记录：独立单行入口卡片，去掉副说明。 */
@Composable
private fun MoreRecordsCard(onOpen: () -> Unit) {
    AppCard(
        modifier = Modifier.clickable(onClick = onOpen),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "更多记录",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Palette.Ink,
                modifier = Modifier.weight(1f),
            )
            Text("›", fontSize = 18.sp, color = Palette.Sub)
        }
    }
}

@Composable
private fun CumulativeMetrics(state: ReviewUiState) {
    val metrics = listOf(
        formatDurationCompact(state.cumulativeMillis) to "累计时长",
        "${state.cumulativeCount}次" to "专注次数",
        formatDurationCompact(state.averageMillis) to "日均时长",
    )
    val baseStyle = LocalTextStyle.current.copy(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
    val measurer = rememberTextMeasurer()
    AppCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val valueWidth = with(LocalDensity.current) {
                (constraints.maxWidth - 2 * 1.dp.roundToPx()) / metrics.size - 2 * 6.dp.roundToPx()
            }
            // 用最长数值的实际排版宽度确定三列共同字号。
            val valueStyle = remember(metrics, valueWidth, baseStyle, measurer) {
                var style = baseStyle
                while (style.fontSize.value > 1f && metrics.any { (value, _) ->
                        measurer.measure(value, style, softWrap = false, maxLines = 1).size.width > valueWidth
                    }
                ) {
                    style = style.copy(fontSize = (style.fontSize.value - 0.5f).sp)
                }
                style
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                metrics.forEachIndexed { index, (value, label) ->
                    if (index > 0) MetricDivider()
                    MetricColumn(value, label, valueStyle, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MetricColumn(value: String, label: String, valueStyle: TextStyle, modifier: Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = valueStyle,
            color = Palette.Ink,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
    }
}

@Composable
private fun MetricDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(32.dp)
            .background(Palette.Divider)
    )
}
