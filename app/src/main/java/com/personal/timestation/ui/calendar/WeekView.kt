package com.personal.timestation.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.R
import com.personal.timestation.core.focus.InvalidReason
import com.personal.timestation.core.focus.TimelineSlice
import com.personal.timestation.core.focus.WeekTimeline
import com.personal.timestation.data.local.CheckInEntity
import com.personal.timestation.data.local.CheckInType
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.components.AppCard
import com.personal.timestation.ui.components.AppSheet
import com.personal.timestation.ui.components.SheetSectionTitle
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.autoTaskColor
import androidx.compose.ui.graphics.compositeOver
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val HourHeight = 58.dp
private val GutterWidth = 32.dp
private val weekdays = listOf("一", "二", "三", "四", "五", "六", "日")

/** 非计时任务的完成标记色：与任务色区分开，避免被误读成一段专注。 */
private val NonTimedMarker = Color(0xFFD9A05B)

/** 打卡标记色：早起暖橙、睡觉靛蓝，均与任务色区分。 */
private val EarlyMarker = Color(0xFFE8A33D)
private val SleepMarker = Color(0xFF6C7BC4)

@Composable
fun WeekTimelineCard(
    weekStart: LocalDate,
    slices: List<TimelineSlice>,
    tasks: List<TaskCard>,
    checkIns: List<CheckInEntity> = emptyList(),
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    modifier: Modifier = Modifier,
) {
    var pickedSlice by remember { mutableStateOf<TimelineSlice?>(null) }
    var pickedTask by remember { mutableStateOf<TaskCard?>(null) }
    var pickedCheckIn by remember { mutableStateOf<CheckInEntity?>(null) }

    val days = remember(weekStart) { (0L..6L).map { weekStart.plusDays(it) } }
    val byDay = remember(slices) { WeekTimeline.byDay(slices) }
    // 颜色按任务稳定分配：任务自己选了色就用它，否则按任务 id 排序后的位置取预设色，
    // 保证同一任务在整周、在月历里都尽量是同一个色（PRD 4.3）。
    val colors = remember(tasks, slices) {
        val ids = (tasks.map { it.taskId } + slices.mapNotNull { it.taskId }).distinct().sorted()
        val explicit = tasks.mapNotNull { card -> card.colorArgb?.let { card.taskId to Color(it) } }.toMap()
        ids.mapIndexed { index, id -> id to (explicit[id] ?: autoTaskColor(index)) }.toMap()
    }
    val completions = remember(tasks, days, zone) { completionMarkers(tasks, days, zone) }

    // 第三次改进 P5：周视图铺满可用宽度，不再套一层带水平内边距的卡片；
    // 时间刻度保留必要宽度，其余宽度均分给七天，日期栏与列线严格对齐。
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(Palette.Surface),
    ) {
        WeekNavRow(
            weekStart = weekStart,
            onPrevious = onPrevious,
            onNext = onNext,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(Dimens.GapMd))
        WeekHeaderRow(days = days, today = today, headerPadding = GutterWidth)
        Spacer(Modifier.height(6.dp))

        val scroll = rememberScrollState()
        // 每次进入周视图、切换周次都从 00:00 开始；同一页面的数据刷新不重置滚动位置。
        LaunchedEffect(weekStart) {
            scroll.scrollTo(0)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scroll)
        ) {
            TimedGrid(
                days = days,
                today = today,
                slicesByDay = byDay,
                completions = completions,
                checkIns = checkIns,
                colors = colors,
                zone = zone,
                onPickSlice = { pickedSlice = it },
                onPickTask = { pickedTask = it },
                onPickCheckIn = { pickedCheckIn = it },
            )
        }
    }

    pickedSlice?.let { slice ->
        RecordDetailSheet(
            slice = slice,
            zone = zone,
            color = colors[slice.taskId] ?: Palette.Sub,
            onDismiss = { pickedSlice = null },
        )
    }
    pickedTask?.let { card ->
        CompletionDetailSheet(card = card, zone = zone, onDismiss = { pickedTask = null })
    }
    pickedCheckIn?.let { checkIn ->
        CheckInDetailSheet(checkIn = checkIn, zone = zone, onDismiss = { pickedCheckIn = null })
    }
}

@Composable
private fun WeekNavRow(
    weekStart: LocalDate,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val weekEnd = weekStart.plusDays(6)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onPrevious),
            contentAlignment = Alignment.Center,
        ) {
            Text("‹", fontSize = 20.sp, color = Palette.Sub)
        }
        Text(
            text = weekTitle(weekStart, weekEnd),
            style = MaterialTheme.typography.titleSmall,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onNext),
            contentAlignment = Alignment.Center,
        ) {
            Text("›", fontSize = 20.sp, color = Palette.Sub)
        }
    }
}

@Composable
private fun WeekHeaderRow(days: List<LocalDate>, today: LocalDate, headerPadding: Dp) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Spacer(Modifier.width(headerPadding))
        days.forEach { day ->
            val isToday = day == today
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = weekdays[day.dayOfWeek.value - 1],
                    fontSize = 11.sp,
                    color = Palette.Sub,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = day.dayOfMonth.toString(),
                        fontSize = 12.sp,
                        fontWeight = if (isToday) FontWeight.Medium else FontWeight.Normal,
                        color = if (isToday) Color.White else Palette.Ink,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimedGrid(
    days: List<LocalDate>,
    today: LocalDate,
    slicesByDay: Map<Long, List<TimelineSlice>>,
    completions: List<CompletionMarker>,
    checkIns: List<CheckInEntity>,
    colors: Map<String, Color>,
    zone: ZoneId,
    onPickSlice: (TimelineSlice) -> Unit,
    onPickTask: (TaskCard) -> Unit,
    onPickCheckIn: (CheckInEntity) -> Unit,
) {
    val totalHeight = HourHeight * 24
    Box(modifier = Modifier.fillMaxWidth().height(totalHeight)) {
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            val gutter = GutterWidth.toPx()
            val column = (size.width - gutter) / 7f
            for (hour in 0..24) {
                val y = HourHeight.toPx() * hour
                drawLine(
                    color = Palette.Divider,
                    start = Offset(gutter, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
            }
            for (hour in 0 until 24) {
                val y = HourHeight.toPx() * (hour + 0.5f)
                drawLine(
                    color = Palette.Divider.copy(alpha = 0.55f),
                    start = Offset(gutter, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)),
                )
            }
            for (index in 0..7) {
                val x = gutter + column * index
                drawLine(
                    color = Palette.Divider.copy(alpha = 0.8f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f,
                )
            }
            for (hour in 0..23) {
                val y = HourHeight.toPx() * hour + 6f
                // 小时刻度文字用原生绘制，避免 48 个 Text 参与布局。
                drawContext.canvas.nativeCanvas.drawText(
                    "%02d:00".format(hour),
                    3.dp.toPx(),
                    y + 20f,
                    android.graphics.Paint().apply {
                        color = 0xFF63736F.toInt()
                        textSize = 8.5.sp.toPx()
                        isAntiAlias = true
                    },
                )
            }
        }

        Row(modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.width(GutterWidth))
            days.forEach { day ->
                val epochDay = day.toEpochDay()
                val isToday = day == today
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.035f)
                            else Color.Transparent
                        )
                ) {
                    slicesByDay[epochDay].orEmpty().forEach { slice ->
                        TimelineBlock(
                            slice = slice,
                            color = colors[slice.taskId] ?: Palette.Sub,
                            onPick = onPickSlice,
                        )
                    }
                    completions.filter { it.epochDay == epochDay }.forEach { marker ->
                        CompletionBlock(marker = marker, onClick = onPickTask)
                    }
                    checkIns.filter { it.epochDay == epochDay }.forEach { checkIn ->
                        CheckInMarker(
                            checkIn = checkIn,
                            minuteOfDay = minuteOfDay(checkIn.atEpochMillis, zone),
                            onClick = { onPickCheckIn(checkIn) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineBlock(
    slice: TimelineSlice,
    color: Color,
    onPick: (TimelineSlice) -> Unit,
) {
    val startMinutes = slice.startMinuteOfDay()
    val height = (HourHeight * (slice.durationMinutes() / 60f)).coerceAtLeast(3.dp)
    // 无效记录用更淡的底 + 虚线边框，但仍看得见（D11a）。
    val background = if (slice.valid) {
        color.copy(alpha = 0.20f).compositeOver(Palette.Surface)
    } else {
        color.copy(alpha = 0.08f).compositeOver(Palette.Surface)
    }

    // 色块内只显示任务完整标题（允许换行），不显示执行时间与时长。
    // 按最终可用宽高实际测量：完整放得下才绘制；放不下整段隐藏，不出现省略号、半字或截断行，
    // 也不为容纳标题拉长色块（色块始终对应真实执行时段）。
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val titleSize = 10.sp
        val availableWidth = with(density) { (maxWidth - 6.dp).toPx() }.toInt()
        val availableHeight = with(density) { (height - 3.dp).toPx() }.toInt()
        var fits = false
        if (availableWidth > 0 && availableHeight > 0) {
            val layout = measurer.measure(
                text = AnnotatedString(slice.title),
                style = TextStyle(fontSize = titleSize, lineHeight = 12.sp, color = Palette.Ink),
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = availableWidth),
            )
            fits = layout.size.height <= availableHeight && layout.size.width <= availableWidth
        }

        Box(
            modifier = Modifier
                .padding(horizontal = 1.dp)
                .offset(y = HourHeight * (startMinutes / 60f))
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(4.dp))
                .background(background)
                .then(
                    if (slice.valid) {
                        Modifier
                    } else {
                        Modifier.drawBehind {
                            drawRoundRect(
                                color = color.copy(alpha = 0.55f),
                                cornerRadius = CornerRadius(4.dp.toPx()),
                                style = Stroke(
                                    width = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(
                                        floatArrayOf(3.dp.toPx(), 2.5.dp.toPx())
                                    ),
                                ),
                            )
                        }
                    }
                )
                .clickable { onPick(slice) }
        ) {
            Row {
                // 左侧色条让同一时段的不同任务即使底色很淡也能分辨。
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(2.dp)
                        .background(color.copy(alpha = if (slice.valid) 0.85f else 0.45f))
                )
                if (fits) {
                    Text(
                        text = slice.title,
                        fontSize = titleSize,
                        lineHeight = 12.sp,
                        color = Palette.Ink,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

/** 非计时任务的完成标记：短、略宽、带勾，不参与专注时长。 */
@Composable
private fun CompletionBlock(marker: CompletionMarker, onClick: (TaskCard) -> Unit) {
    val top = HourHeight * (marker.minuteOfDay / 60f)
    Row(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .offset(y = top - 6.dp)
            .fillMaxWidth()
            .height(14.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(NonTimedMarker.copy(alpha = 0.92f))
            .clickable { onClick(marker.card) }
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_check),
            contentDescription = marker.card.title,
            tint = Color.White,
            modifier = Modifier.size(9.dp),
        )
    }
}

private val recordDateFormat = DateTimeFormatter.ofPattern("uuuu年M月d日 EEE", Locale.SIMPLIFIED_CHINESE)

@Composable
private fun RecordDetailSheet(slice: TimelineSlice, zone: ZoneId, color: Color, onDismiss: () -> Unit) {
    val date = LocalDate.ofEpochDay(slice.epochDay)
    val endDate = Instant.ofEpochMilli(slice.endMillisExclusive).atZone(zone).toLocalDate()
    val start = WeekTimeline.clockText(slice.startMillis, zone)
    val end = WeekTimeline.clockText(slice.endMillisExclusive, zone)
    val range = if (date == endDate) "$start–$end" else "$start–次日 $end"

    TimelineSummarySheet(
        title = slice.title,
        date = date,
        summary = range,
        secondarySummary = durationText(slice.durationMinutes()),
        color = color,
        onDismiss = onDismiss,
    )
}

@Composable
private fun CompletionDetailSheet(card: TaskCard, zone: ZoneId, onDismiss: () -> Unit) {
    val millis = card.completedAtEpochMillis ?: return
    TimelineSummarySheet(
        title = card.title,
        date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate(),
        summary = "${WeekTimeline.clockText(millis, zone)}完成",
        color = NonTimedMarker,
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineSummarySheet(
    title: String,
    date: LocalDate,
    summary: String,
    color: Color,
    onDismiss: () -> Unit,
    secondarySummary: String? = null,
) {
    AppSheet(title = null, onDismiss = onDismiss) {
        Spacer(Modifier.height(Dimens.GapSm))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier.width(3.dp).fillMaxHeight()
                    .background(color, RoundedCornerShape(2.dp)),
            )
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Palette.Ink,
                )
                Text(date.format(recordDateFormat), style = MaterialTheme.typography.bodySmall, color = Palette.Sub)
            }
        }
        Spacer(Modifier.height(Dimens.GapMd))
        FlowRow(
            modifier = Modifier.fillMaxWidth()
                .background(color.copy(alpha = 0.14f), RoundedCornerShape(Dimens.RadiusButton))
                .padding(horizontal = Dimens.GapMd, vertical = Dimens.GapSm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Dimens.GapXs),
        ) {
            Text(
                summary,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = Palette.Ink,
                modifier = Modifier.padding(end = Dimens.GapSm).alignByBaseline(),
            )
            if (secondarySummary != null) {
                Text(
                    secondarySummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Sub,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.Sub)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
    }
}

/** 打卡标记：贴右边缘的小圆点，加白描边，与专注色块叠在同一时刻也分得清。 */
@Composable
private fun CheckInMarker(checkIn: CheckInEntity, minuteOfDay: Int, onClick: () -> Unit) {
    val color = if (checkIn.type == CheckInType.EARLY) EarlyMarker else SleepMarker
    val top = HourHeight * (minuteOfDay / 60f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .offset(y = top - 6.dp)
            .padding(end = 2.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.5.dp, Color.White, CircleShape)
                .clickable(onClick = onClick)
        )
    }
}

private fun minuteOfDay(millis: Long, zone: ZoneId): Int {
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    return time.hour * 60 + time.minute
}

@Composable
private fun CheckInDetailSheet(checkIn: CheckInEntity, zone: ZoneId, onDismiss: () -> Unit) {
    AppSheet(title = "打卡记录", onDismiss = onDismiss) {
        DetailRow("类型", if (checkIn.type == CheckInType.EARLY) "早起打卡" else "睡觉打卡")
        DetailRow("时间", WeekTimeline.clockText(checkIn.atEpochMillis, zone))
        DetailRow("日期", LocalDate.ofEpochDay(checkIn.epochDay).toString())
    }
}

private data class CompletionMarker(
    val card: TaskCard,
    val epochDay: Long,
    val minuteOfDay: Int,
)

/** 非计时任务在完成时刻的标记；计时任务不画（PRD 8.3）。 */
private fun completionMarkers(
    tasks: List<TaskCard>,
    days: List<LocalDate>,
    zone: ZoneId,
): List<CompletionMarker> {
    val valid = days.map { it.toEpochDay() }.toSet()
    return tasks.mapNotNull { card ->
        val millis = card.completedAtEpochMillis ?: return@mapNotNull null
        if (card.hasTimer) return@mapNotNull null
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val epochDay = time.toLocalDate().toEpochDay()
        if (epochDay !in valid) return@mapNotNull null
        CompletionMarker(card, epochDay, time.hour * 60 + time.minute)
    }
}

private fun weekTitle(start: LocalDate, end: LocalDate): String =
    if (start.year == end.year && start.month == end.month) {
        "${start.monthValue}月${start.dayOfMonth}日—${end.monthValue}月${end.dayOfMonth}日"
    } else if (start.year == end.year) {
        "${start.monthValue}月${start.dayOfMonth}日—${end.monthValue}月${end.dayOfMonth}日"
    } else {
        "${start.year}年${start.monthValue}月${start.dayOfMonth}日—${end.year}年${end.monthValue}月${end.dayOfMonth}日"
    }

private fun durationText(minutes: Float): String {
    val rounded = minutes.roundToInt()
    return when {
        rounded < 1 -> "不足 1 分钟"
        rounded < 60 -> "$rounded 分钟"
        rounded % 60 == 0 -> "${rounded / 60} 小时"
        else -> "${rounded / 60} 小时 ${rounded % 60} 分"
    }
}
