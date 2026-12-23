package com.personal.timestation.ui.taskeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.R
import com.personal.timestation.data.local.RecurrenceType
import com.personal.timestation.data.local.TagEntity
import com.personal.timestation.data.local.TimerMode
import com.personal.timestation.data.repository.RepeatSpec
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val weekdayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
private val monthLabel = DateTimeFormatter.ofPattern("yyyy年M月")

@Composable
private fun SelectRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else Palette.Ink,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
            Spacer(Modifier.width(8.dp))
        }
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
fun DatePanel(
    initial: LocalDate?,
    allowClear: Boolean,
    onPick: (LocalDate) -> Unit,
    onClear: () -> Unit,
    /** 可选的最早日期：设置截止日时为今天，早于今天的日期不提交并提示"该日期无效"。 */
    minDate: LocalDate? = null,
    compactForStatistics: Boolean = false,
) {
    var month by remember { mutableStateOf(YearMonth.from(initial ?: LocalDate.now())) }
    var invalid by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    if (allowClear) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "截止日期",
                style = MaterialTheme.typography.titleMedium,
                color = Palette.Ink,
                modifier = Modifier.weight(1f),
            )
            Text(
                "清除截止",
                style = MaterialTheme.typography.labelMedium,
                color = Palette.Overdue,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClear)
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
            )
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "‹",
            fontSize = 20.sp,
            color = Palette.Sub,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { month = month.minusMonths(1) }
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(month.format(monthLabel), style = MaterialTheme.typography.titleSmall, color = Palette.Ink)
        Spacer(Modifier.weight(1f))
        Text(
            "›",
            fontSize = 20.sp,
            color = Palette.Sub,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { month = month.plusMonths(1) }
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth()) {
        weekdayLabels.forEach {
            Text(
                it,
                fontSize = 11.sp,
                color = Palette.Sub,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(Modifier.height(4.dp))

    val first = month.atDay(1)
    val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
    Column {
        repeat(6) { row ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { col ->
                    val date = gridStart.plusDays((row * 7 + col).toLong())
                    val inMonth = date.month == month.month
                    val selected = date == initial
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .padding(2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    selected -> MaterialTheme.colorScheme.primary
                                    date == today -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else -> Color.Transparent
                                },
                            )
                            .then(if (compactForStatistics) Modifier.semantics {
                                contentDescription = date.toString()
                            } else Modifier)
                            .clickable {
                                if (minDate != null && date.isBefore(minDate)) {
                                    invalid = true
                                } else {
                                    invalid = false
                                    onPick(date)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = date.dayOfMonth.toString(),
                            fontSize = 13.sp,
                            color = when {
                                selected -> Color.White
                                date == today -> MaterialTheme.colorScheme.primary
                                !inMonth -> Palette.Sub.copy(alpha = 0.4f)
                                else -> Palette.Ink
                            },
                        )
                    }
                }
            }
        }
    }

    // 无效日期就地提示，保留面板供继续修改；改为有效日期后提示消失并回收高度。
    if (invalid) {
        Spacer(Modifier.height(6.dp))
        Text(
            "该日期无效",
            fontSize = 12.sp,
            color = Palette.Overdue,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun RepeatPanel(
    current: RepeatSpec?,
    cutoff: LocalDate?,
    onPick: (RepeatSpec?, LocalDate?) -> Unit,
) {
    var type by remember { mutableStateOf(current?.type) }
    var mask by remember { mutableIntStateOf(current?.weekdaysMask ?: 0) }
    var days by remember(current) {
        mutableStateOf(
            current?.monthDaysCsv
                ?.split(',')
                ?.mapNotNull { it.toIntOrNull() }
                ?.toSet()
                ?: emptySet()
        )
    }
    var interval by remember { mutableIntStateOf(current?.intervalDays ?: 2) }

    Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        SelectRow("不重复", type == null, { onPick(null, null) })
        SelectRow("每天", type == RecurrenceType.DAILY, {
            onPick(RepeatSpec(type = RecurrenceType.DAILY), cutoff)
        })
        SelectRow("每周指定几天", type == RecurrenceType.WEEKLY_DAYS, {
            type = RecurrenceType.WEEKLY_DAYS
        })
        if (type == RecurrenceType.WEEKLY_DAYS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                weekdayLabels.forEachIndexed { index, label ->
                    val bit = 1 shl index
                    val on = mask and bit != 0
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (on) MaterialTheme.colorScheme.primary else Palette.Background
                            )
                            .clickable { mask = mask xor bit },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 13.sp, color = if (on) Color.White else Palette.Sub)
                    }
                }
            }
        }

        SelectRow("每月指定日期", type == RecurrenceType.MONTHLY_DAYS, {
            type = RecurrenceType.MONTHLY_DAYS
        })
        if (type == RecurrenceType.MONTHLY_DAYS) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                (1..31).chunked(7).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { day ->
                            val on = day in days
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .padding(2.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (on) MaterialTheme.colorScheme.primary else Palette.Background)
                                    .clickable {
                                        days = if (on) days - day else days + day
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$day",
                                    fontSize = 12.sp,
                                    color = if (on) Color.White else Palette.Sub,
                                )
                            }
                        }
                        repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        SelectRow("每隔几天", type == RecurrenceType.INTERVAL_DAYS, {
            type = RecurrenceType.INTERVAL_DAYS
        })
        if (type == RecurrenceType.INTERVAL_DAYS) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("每", style = MaterialTheme.typography.bodyMedium, color = Palette.Sub)
                Spacer(Modifier.width(8.dp))
                StepButton("-") { if (interval > 2) interval-- }
                Text(
                    "$interval",
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.Ink,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
                StepButton("+") { if (interval < 30) interval++ }
                Spacer(Modifier.width(8.dp))
                Text("天", style = MaterialTheme.typography.bodyMedium, color = Palette.Sub)
            }
        }

        SelectRow("每天但跳过节假日", type == RecurrenceType.DAILY_SKIP_HOLIDAYS, {
            onPick(RepeatSpec(type = RecurrenceType.DAILY_SKIP_HOLIDAYS), cutoff)
        })
    }

    Spacer(Modifier.height(10.dp))

    PrimaryTextButton(
        text = "完成",
        enabled = type == null || when (type) {
            RecurrenceType.WEEKLY_DAYS -> mask != 0
            RecurrenceType.MONTHLY_DAYS -> days.isNotEmpty()
            else -> true
        },
    ) {
        val spec = type?.let {
            RepeatSpec(
                type = it,
                intervalDays = if (it == RecurrenceType.INTERVAL_DAYS) interval else null,
                weekdaysMask = if (it == RecurrenceType.WEEKLY_DAYS) mask else null,
                monthDaysCsv = if (it == RecurrenceType.MONTHLY_DAYS) {
                    days.sorted().joinToString(",")
                } else {
                    null
                },
            )
        }
        onPick(spec, cutoff)
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Palette.Background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 16.sp, color = Palette.Ink)
    }
}

@Composable
fun ReminderPanel(
    current: Int?,
    onPick: (Int?) -> Unit,
    /** 校验"时:分"是否可用；返回 false 时只提示，不关闭面板、不提交。 */
    validate: (Int) -> Boolean = { true },
) {
    // 主动打开提醒面板时默认选中"到点提醒"；已有提醒保留原时间（第二次改进 P5）。
    var hour by remember { mutableIntStateOf((current ?: 480) / 60) }
    var minute by remember { mutableIntStateOf((current ?: 480) % 60) }
    var enabled by remember { mutableStateOf(true) }
    var invalid by remember { mutableStateOf(false) }

    SelectRow("不提醒", !enabled, {
        enabled = false
        invalid = false
    })
    SelectRow("到点提醒", enabled, { enabled = true })

    if (enabled) {
        Spacer(Modifier.height(10.dp))
        HourMinuteWheel(hour, minute, { hour = it }, { minute = it })
        if (invalid) {
            Spacer(Modifier.height(8.dp))
            Text(
                "该时间无效",
                fontSize = 12.sp,
                color = Palette.Overdue,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }

    Spacer(Modifier.height(12.dp))
    PrimaryTextButton(text = "完成") {
        if (!enabled) {
            invalid = false
            onPick(null)
        } else {
            // 提交值与居中显示值完全一致：滚轮状态在滚动/吸附过程中已同步为居中的那一项。
            val value = hour * 60 + minute
            if (validate(value)) {
                invalid = false
                onPick(value)
            } else {
                invalid = true
                enabled = true
            }
        }
    }
}

@Composable
internal fun HourMinuteWheel(hour: Int, minute: Int, onHour: (Int) -> Unit, onMinute: (Int) -> Unit) {
    // 两组等宽，"时/分"固定在滚轮中间行；单位宽度一致，冒号始终位于选择器水平中轴。
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NumberWheel(values = (0..23).toList(), selected = hour, onSelect = onHour)
        WheelUnit("时")
        Text(
            ":",
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            color = Palette.Ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(22.dp),
        )
        NumberWheel(values = (0..59).toList(), selected = minute, onSelect = onMinute)
        WheelUnit("分")
    }
}

/** 滚轮旁固定不动的单位文字，与选中行同一水平线。 */
@Composable
private fun WheelUnit(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        color = Palette.Sub,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(18.dp),
    )
}

/**
 * 数字滚轮（第三次改进 P1）。
 *
 * - 固定行高 + 上下等量内边距：首尾（00 / 23、00 / 59）也能完整停在选中行；
 * - 松手后由吸附滚动对齐到最近一项，正常滚动本身就会改变选中值，不需要再点数字；
 * - 点击某一项会把它滚动并吸附到同一选中行，选中值与显示值只有一个来源；
 * - 不做无限循环滚动，避免首尾跳变。
 */
@Composable
private fun NumberWheel(
    values: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemHeight = 30.dp
    val visibleRows = 5
    val listState = rememberLazyListState()
    val fling = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(listState)
    val scope = rememberCoroutineScope()

    /** 当前居中项：滚动过程中持续跟随，松手吸附后即为选中值。 */
    val centered by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            if (info.visibleItemsInfo.isEmpty()) {
                null
            } else {
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                info.visibleItemsInfo.minByOrNull { item ->
                    kotlin.math.abs(item.offset + item.size / 2f - center)
                }?.index
            }
        }
    }

    // 首次布局：先把既有值对齐到选中行，再开始回传居中值。
    // 否则第一帧的"第 0 项"会被当成用户选择，把 08:00 之类的既有提醒改写成 00:00。
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val index = values.indexOf(selected)
        if (index > 0) listState.scrollToItem(index)
        withFrameNanos { }
        ready = true
    }

    // 居中项变化即更新选中值（滚动、惯性、点击都会走到这里）。
    LaunchedEffect(centered, ready) {
        if (!ready) return@LaunchedEffect
        val index = centered ?: return@LaunchedEffect
        values.getOrNull(index)?.let { if (it != selected) onSelect(it) }
    }

    // 外部值变化（例如重新打开面板）时，把对应项对齐到选中行。
    LaunchedEffect(selected, ready) {
        if (!ready) return@LaunchedEffect
        val index = values.indexOf(selected)
        if (index >= 0 && index != centered && !listState.isScrollInProgress) {
            listState.scrollToItem(index)
        }
    }

    // 滚动停下后做一次精确对中，避免停在两项之间。
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                val index = centered ?: return@collect
                val info = listState.layoutInfo
                val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@collect
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                val delta = item.offset + item.size / 2f - center
                if (kotlin.math.abs(delta) > 1f) {
                    listState.animateScrollToItem(index)
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = fling,
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = itemHeight * (visibleRows - 1) / 2),
        modifier = modifier
            .width(56.dp)
            .height(itemHeight * visibleRows),
    ) {
        itemsIndexed(values) { index, value ->
            val on = index == centered
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
                    .clickable {
                        // 点击也走同一条"滚动并吸附"路径，选中值不会被点击值直接改写。
                        scope.launch { listState.animateScrollToItem(index) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "%02d".format(value),
                    fontSize = if (on) 18.sp else 15.sp,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                    color = if (on) MaterialTheme.colorScheme.primary else Palette.Sub,
                )
            }
        }
    }
}

@Composable
fun TimerPanel(
    mode: String,
    minutes: Int?,
    onPick: (String, Int?) -> Unit,
) {
    var custom by remember { mutableStateOf((minutes ?: 25).toString()) }

    SelectRow("不计时", mode == TimerMode.NONE, { onPick(TimerMode.NONE, null) })
    SelectRow("番茄 25 分钟", mode == TimerMode.COUNTDOWN && minutes == 25, {
        onPick(TimerMode.COUNTDOWN, 25)
    })
    SelectRow("番茄 35 分钟", mode == TimerMode.COUNTDOWN && minutes == 35, {
        onPick(TimerMode.COUNTDOWN, 35)
    })
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("自定义分钟", style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
        Spacer(Modifier.weight(1f))
        BasicTextField(
            value = custom,
            onValueChange = { input -> custom = input.filter { it.isDigit() }.take(3) },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = Palette.Ink, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .width(64.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Palette.Background)
                .padding(horizontal = 8.dp, vertical = 7.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "确定",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    val value = custom.toIntOrNull()?.coerceIn(1, 180) ?: 25
                    custom = value.toString()
                    onPick(TimerMode.COUNTDOWN, value)
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
    SelectRow("正计时", mode == TimerMode.STOPWATCH, { onPick(TimerMode.STOPWATCH, null) })
}

@Composable
fun ColorPanel(
    current: Int?,
    onPick: (Int?) -> Unit,
) {
    SelectRow("自动分配", current == null, { onPick(null) })
    Spacer(Modifier.height(14.dp))
    // 手动选色列表：十色一行、按可用宽度等分，圆形同尺寸，不换行不滚动（第二次改进 P6）。
    val colors = Palette.ManualTaskColors
    Row(modifier = Modifier.fillMaxWidth()) {
        colors.forEach { color ->
            val argb = color.value.toLong().let { (it shr 32).toInt() }
            val selected = current == argb
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 2.dp else 0.dp,
                            color = if (selected) Palette.Ink else Color.Transparent,
                            shape = CircleShape,
                        )
                        .clickable { onPick(argb) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
fun TagPanel(
    tags: List<TagEntity>,
    current: String?,
    onPick: (String?) -> Unit,
    onCreate: (String) -> Unit,
) {
    var newName by remember { mutableStateOf("") }

    SelectRow("无标签", current == null, { onPick(null) })
    Column(modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
        tags.forEach { tag ->
            SelectRow(tag.name, current == tag.id, { onPick(tag.id) })
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = newName,
            onValueChange = { newName = it.take(12) },
            singleLine = true,
            textStyle = TextStyle(fontSize = 14.sp, color = Palette.Ink),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.Background)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { inner ->
                Box {
                    if (newName.isEmpty()) {
                        Text("新建标签", fontSize = 14.sp, color = Palette.Completed)
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (newName.isNotBlank()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                )
                .clickable(enabled = newName.isNotBlank()) {
                    onCreate(newName.trim())
                    newName = ""
                }
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text("添加", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

@Composable
private fun PrimaryTextButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(Dimens.RadiusButton))
            .background(
                if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}
