package com.personal.timestation.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.ui.theme.Palette
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val weekdayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

/** 固定不动的星期标题行，与日期条七列一一对齐（滑动时也不跟着动）。 */
@Composable
fun WeekdayHeader(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth()) {
        weekdayLabels.forEach { label ->
            Text(
                text = label,
                fontSize = 12.sp,
                color = Palette.Sub.copy(alpha = 0.75f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 清单日期条：左右滑动换周，停稳后七天对齐；轻点仍是选日期。
 *
 * 第三次改进：原实现用 HorizontalPager 承载页面。实测锁屏解锁恢复后，Pager 的子组合
 * 在测量阶段被反复重建：解冻 2 秒内堆内存从 3.4MB 涨到 200MB 以上，主线程进入
 * GC 抖动（ANR trace: Input dispatching timed out，主线程 WaitingForGcToComplete），
 * 表现为解锁后整页不能点击。这里改为"三周静态排布 + 位移"的自绘实现，
 * 不涉及子组合布局；手势与动画只写自身状态，不会再进入测量循环。
 * 跟手位移、松手吸附、点击选日的行为与原实现一致。
 */
@Composable
fun WeekDateStrip(
    weekStart: LocalDate,
    selected: LocalDate,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit,
    onSwipeWeek: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var widthPx by remember { mutableFloatStateOf(0f) }
    val dragOffset = remember { Animatable(0f) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clipToBounds()
            .testTag("week-date-strip")
            .onSizeChanged { if (it.width > 0) widthPx = it.width.toFloat() }
            .pointerInput(weekStart) {
                detectHorizontalDragGestures(
                    onDragCancel = {
                        scope.launch { dragOffset.animateTo(0f, tween(140)) }
                    },
                    onDragEnd = {
                        val width = widthPx
                        if (width <= 0f) return@detectHorizontalDragGestures
                        val threshold = width * 0.22f
                        val direction = when {
                            dragOffset.value <= -threshold -> 1
                            dragOffset.value >= threshold -> -1
                            else -> 0
                        }
                        scope.launch {
                            if (direction == 0) {
                                dragOffset.animateTo(0f, tween(160))
                            } else {
                                // 相邻周已预渲染：先滑到边缘，再换周并把位移归零；
                                // 换周后新周正好居中，画面不出现空白或跳动。
                                dragOffset.animateTo(if (direction > 0) -width else width, tween(140))
                                onSwipeWeek(direction)
                                dragOffset.snapTo(0f)
                            }
                        }
                    },
                ) { change, dragAmount ->
                    change.consume()
                    if (widthPx > 0f) {
                        scope.launch {
                            dragOffset.snapTo((dragOffset.value + dragAmount).coerceIn(-widthPx, widthPx))
                        }
                    }
                }
            },
    ) {
        val pageWidth = maxWidth
        val pageWidthPx = with(density) { pageWidth.toPx() }
        // 三页各自绝对定位：当前周固定在中轴 0，前后周分别偏移 ±一页宽。
        // 不用"整体 3 页宽 + 位移"的写法，避免父级约束把整行压回一页宽导致相邻周错位。
        for (shift in -1..1) {
            val start = weekStart.plusWeeks(shift.toLong())
            Row(
                modifier = Modifier
                    .offset {
                        IntOffset((shift * pageWidthPx + dragOffset.value).roundToInt(), 0)
                    }
                    .width(pageWidth)
                    .height(42.dp),
            ) {
                repeat(7) { index ->
                    val day = start.plusDays(index.toLong())
                    DayCell(
                        day = day,
                        selected = day == selected,
                        today = day == today,
                        onClick = { onSelect(day) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: LocalDate,
    selected: Boolean,
    today: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 38.dp)
                .clip(RoundedCornerShape(12.dp))
                // 未选中时今天用浅主题色底块；今天被选中时沿用原选中样式，不叠加两层。
                .background(
                    when {
                        selected -> MaterialTheme.colorScheme.primary
                        today -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else -> Color.Transparent
                    }
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.dayOfMonth.toString(),
                fontSize = 16.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                color = when {
                    selected -> Color.White
                    today -> MaterialTheme.colorScheme.primary
                    else -> Palette.Ink
                },
            )
        }
    }
}

/** 月份标题行：如"2026年10月"。 */
@Composable
fun MonthCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 13.sp,
        color = Palette.Sub,
        modifier = modifier,
    )
}

@Composable
fun DateHeadline(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = Palette.Ink,
        modifier = modifier,
    )
}

@Composable
fun SectionGap() {
    Spacer(Modifier.height(16.dp))
}
