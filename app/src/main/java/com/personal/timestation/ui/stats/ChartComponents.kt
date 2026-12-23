package com.personal.timestation.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.timestation.core.focus.IntervalSplitter
import com.personal.timestation.core.stats.ChartScale
import com.personal.timestation.core.stats.NormalizedDistribution
import com.personal.timestation.ui.theme.Palette
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.components.AppCard
import kotlin.math.roundToInt

internal val FocusChartPadding = PaddingValues(horizontal = Dimens.CardPadding, vertical = 10.dp)

@Composable
internal fun FocusChartTitle(title: String) {
    Text(
        title, Modifier.fillMaxWidth(), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
        color = Palette.Ink, textAlign = TextAlign.Center,
    )
}

@Composable
internal fun FocusChartHeader(title: String, label: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    FocusChartTitle(title)
    Spacer(Modifier.height(2.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FocusChartArrow("‹", onPrevious)
        Text(label, fontSize = 12.sp, color = Palette.Ink, maxLines = 1)
        FocusChartArrow("›", onNext)
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun FocusChartArrow(text: String, onClick: () -> Unit) {
    Box(
        Modifier.width(32.dp).heightIn(min = 28.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, color = Palette.Sub)
    }
}

@Composable
internal fun DistributionCard(
    title: String,
    date: String,
    buckets: LongArray,
    days: Int,
    emptyText: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    AppCard(contentPadding = FocusChartPadding) {
        FocusChartHeader(title, date, onPrevious, onNext)
        if (buckets.all { it == 0L }) {
            ChartEmpty(emptyText)
        } else {
            HourDistributionChart(buckets, days)
        }
    }
}

private fun DrawScope.chartText(
    text: String,
    x: Float,
    y: Float,
    sizeSp: Float = 9f,
    color: Int = 0xFF63736F.toInt(),
    align: android.graphics.Paint.Align = android.graphics.Paint.Align.CENTER,
) {
    drawContext.canvas.nativeCanvas.drawText(
        text,
        x,
        y,
        android.graphics.Paint().apply {
            this.color = color
            textSize = sizeSp.sp.toPx()
            isAntiAlias = true
            textAlign = align
        },
    )
}

private fun hourLabel(millis: Long): String = when {
    millis % ChartScale.HOUR == 0L -> "${millis / ChartScale.HOUR}小时"
    else -> "${millis / 60_000}分"
}

/**
 * 归一化柱顶标签：先检查实际展示值是否满一分钟，再四舍五入显示。
 */
internal fun normalizedMinuteLabel(millis: Long): String? =
    if (millis < 60_000L) null else "${kotlin.math.round(millis / 60_000.0).toInt()}分"

/**
 * 18 组时段分布。
 * [days] 用于归一化，纵轴范围固定为 0 到 1 小时。
 * 普通小时柱 = 总毫秒 ÷ 天数，凌晨合并柱 = 总毫秒 ÷（天数 × 7），满一分钟才显示柱顶标注。
 */
@Composable
fun HourDistributionChart(
    buckets: LongArray,
    days: Int,
    modifier: Modifier = Modifier,
    barColor: Color = MaterialTheme.colorScheme.primary,
    chartHeight: androidx.compose.ui.unit.Dp = 206.dp,
) {
    val normalized = NormalizedDistribution.hourlyMillis(buckets, days)
    // 纵轴固定 1 小时；只显示这一条刻度文字。
    val scale = ChartScale(ChartScale.HOUR, ChartScale.HOUR)
    Canvas(modifier = modifier.fillMaxWidth().height(chartHeight)) {
        val left = 34.dp.toPx()
        val right = 4.dp.toPx()
        val top = 22.dp.toPx()
        val bottom = 24.dp.toPx()
        val chartWidth = size.width - left - right
        val plotHeight = size.height - top - bottom
        // 纵轴补回 0 小时刻度并与基线对齐；上限 1 小时保持不变（第三次改进 P10/P11）。
        scale.ticks.forEach { tick ->
            val y = top + plotHeight * (1f - scale.fraction(tick))
            drawLine(Palette.Divider, Offset(left, y), Offset(size.width - right, y), strokeWidth = 1f)
            if (tick == scale.maxMillis || tick == 0L) {
                chartText(hourLabel(tick), left - 6.dp.toPx(), y + 3.dp.toPx(), align = android.graphics.Paint.Align.RIGHT)
            }
        }
        val slot = chartWidth / IntervalSplitter.BUCKET_COUNT
        val barWidth = slot * 0.58f
        buckets.forEachIndexed { index, rawValue ->
            val value = normalized[index]
            val x = left + slot * index + (slot - barWidth) / 2f
            val height = plotHeight * scale.fraction(value)
            val visibleHeight = height.coerceAtLeast(if (rawValue > 0) 2f else 0f)
            drawRoundRect(
                color = if (index == 0) barColor.copy(alpha = 0.45f) else barColor,
                topLeft = Offset(x, top + plotHeight - visibleHeight),
                size = Size(barWidth, visibleHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
            )
            val label = if (index == 0) "~" else "${index + 6}"
            chartText(label, left + slot * index + slot / 2f, size.height - 12.dp.toPx(), sizeSp = 8f)
            // 柱体保留，标注按归一化时长判定。
            normalizedMinuteLabel(value)?.let { duration ->
                val levelOffset = if (index % 2 == 0) 0f else 11.dp.toPx()
                chartText(
                    duration,
                    x + barWidth / 2f,
                    (top + plotHeight - height - 4.dp.toPx() - levelOffset).coerceAtLeast(10.dp.toPx()),
                    sizeSp = 7.5f,
                    color = 0xFF182C2A.toInt(),
                )
            }
        }
    }
}

data class LinePoint(val label: String, val millis: Long)

/**
 * 月度每日 / 年度每月折线图（第二次改进 P13/P14）。
 * 纵轴刻度固定在左侧固定区域，横滑只移动绘图区；非零节点旁显示该日/该月真实总时长。
 */
@Composable
fun WindowLineChart(
    points: List<LinePoint>,
    visibleCount: Int,
    yearly: Boolean,
    modifier: Modifier = Modifier,
    /** 非零节点旁显示真实时长标注（月度/年度统计要求）。 */
    showPointLabels: Boolean = false,
) {
    if (points.isEmpty()) return
    val slotWidth = 52.dp
    val scroll = rememberScrollState()
    val scale = if (yearly) ChartScale.yearly(points.map { it.millis }) else ChartScale.daily(points.map { it.millis })
    val color = MaterialTheme.colorScheme.primary
    val axisWidth = 38.dp
    val chartHeight = 206.dp
    val topPad = 26.dp
    val bottomPad = 24.dp
    val contentWidth = slotWidth * points.size + axisWidth

    Row(modifier = modifier.fillMaxWidth()) {
        // 固定纵轴：横滑时始终可见，刻度与绘图区共用同一高度与比例。
        Canvas(modifier = Modifier.width(axisWidth).height(chartHeight)) {
            val top = topPad.toPx()
            val plotHeight = size.height - top - bottomPad.toPx()
            scale.ticks.forEach { tick ->
                val y = top + plotHeight * (1f - scale.fraction(tick))
                chartText(hourLabel(tick), size.width - 6.dp.toPx(), y + 3.dp.toPx(), align = android.graphics.Paint.Align.RIGHT)
            }
        }
        Box(modifier = Modifier.weight(1f).horizontalScroll(scroll)) {
            Canvas(modifier = Modifier.width(contentWidth).height(chartHeight)) {
                val left = 4.dp.toPx()
                val right = 10.dp.toPx()
                val top = topPad.toPx()
                val bottom = bottomPad.toPx()
                val chartWidth = size.width - left - right
                val plotHeight = size.height - top - bottom
                scale.ticks.forEach { tick ->
                    val y = top + plotHeight * (1f - scale.fraction(tick))
                    drawLine(Palette.Divider, Offset(left, y), Offset(size.width - right, y), strokeWidth = 1f)
                }
                val step = chartWidth / points.size
                val centers = points.mapIndexed { index, point ->
                    Offset(
                        left + step * index + step / 2f,
                        top + plotHeight * (1f - scale.fraction(point.millis)),
                    )
                }
                // 面积只作辅助，不参与读数。
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(centers.first().x, top + plotHeight)
                    centers.forEach { lineTo(it.x, it.y) }
                    lineTo(centers.last().x, top + plotHeight)
                    close()
                }
                drawPath(path, color.copy(alpha = 0.10f))
                centers.zipWithNext { a, b -> drawLine(color, a, b, strokeWidth = 2.dp.toPx()) }
                centers.forEachIndexed { index, center ->
                    drawCircle(Palette.Surface, radius = 4.dp.toPx(), center = center)
                    drawCircle(color, radius = 4.dp.toPx(), center = center, style = Stroke(1.5.dp.toPx()))
                    chartText(points[index].label, center.x, size.height - 10.dp.toPx(), sizeSp = 8f)
                    // 非零节点标注真实总时长；满高节点标注放到节点下方，长文本左右钳制不裁切。
                    if (showPointLabels && points[index].millis > 0L) {
                        val text = formatDurationCompact(points[index].millis)
                        val nearTop = center.y < top + 26.dp.toPx()
                        val levelOffset = if (index % 2 == 0) 0f else 11.dp.toPx()
                        val y = if (nearTop) {
                            center.y + 16.dp.toPx() + levelOffset
                        } else {
                            center.y - 8.dp.toPx() - levelOffset
                        }
                        drawClampedText(text, center.x, y, leftEnd = left + 2.dp.toPx(), rightEnd = size.width - right - 2.dp.toPx())
                    }
                }
            }
        }
    }
}

/** 居中标注按文本宽度钳制在绘图区内，避免左右边缘节点标签被裁掉。 */
private fun DrawScope.drawClampedText(text: String, centerX: Float, baselineY: Float, leftEnd: Float, rightEnd: Float) {
    val paint = android.graphics.Paint().apply {
        color = 0xFF182C2A.toInt()
        textSize = 7.5f.sp.toPx()
        isAntiAlias = true
        textAlign = android.graphics.Paint.Align.CENTER
    }
    val half = paint.measureText(text) / 2f
    val x = centerX.coerceIn(leftEnd + half, rightEnd - half)
    drawContext.canvas.nativeCanvas.drawText(text, x, baselineY, paint)
}

data class DonutEntry(val label: String, val millis: Long, val color: Color)

/**
 * 实心饼图：扇区从 12 点方向开始，占比不小于 8% 的扇区内标百分比。
 * 总时长与图例不画在图内，由页面按剩余空间另行排布。
 */
@Composable
fun SolidPieChart(
    entries: List<DonutEntry>,
    modifier: Modifier = Modifier,
) {
    val total = entries.sumOf { it.millis }.coerceAtLeast(1L)
    Canvas(modifier = modifier) {
        val diameter = size.minDimension
        val radius = diameter / 2f
        var start = -90f
        entries.forEach { entry ->
            val sweep = entry.millis.toFloat() / total * 360f
            drawArc(
                color = entry.color,
                startAngle = start,
                sweepAngle = sweep,
                useCenter = true,
                topLeft = Offset.Zero,
                size = Size(diameter, diameter),
            )
            if (sweep >= 28f) {
                val mid = Math.toRadians((start + sweep / 2f).toDouble())
                val cx = radius + radius * 0.62f * Math.cos(mid).toFloat()
                val cy = radius + radius * 0.62f * Math.sin(mid).toFloat()
                val percent = (entry.millis * 100.0 / total).roundToInt()
                chartText(
                    text = "$percent%",
                    x = cx,
                    y = cy + 4.dp.toPx(),
                    sizeSp = 11f,
                    // 扇区色来自任务色，深浅不定：按亮度选文字色，浅底用深字。
                    color = if (entry.color.luminance() > 0.35f) {
                        0xFF1F2A28.toInt()
                    } else {
                        0xFFFFFFFF.toInt()
                    },
                )
            }
            start += sweep
        }
    }
}

@Composable
fun DonutChart(entries: List<DonutEntry>, centerText: String, modifier: Modifier = Modifier) {
    val total = entries.sumOf { it.millis }.coerceAtLeast(1L)
    Box(modifier = modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(132.dp)) {
            val stroke = 18.dp.toPx()
            val diameter = size.minDimension - stroke
            val topLeft = Offset(stroke / 2f, stroke / 2f)
            var start = -90f
            entries.forEach { entry ->
                val sweep = entry.millis.toFloat() / total * 360f
                drawArc(
                    color = entry.color,
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(diameter, diameter),
                    style = Stroke(width = stroke),
                )
                start += sweep
            }
        }
        Text(centerText, style = MaterialTheme.typography.titleSmall, color = Palette.Ink, textAlign = TextAlign.Center)
    }
}
