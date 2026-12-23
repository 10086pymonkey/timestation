package com.personal.timestation.core.stats

import java.time.LocalDate
import kotlin.math.ceil

/** 统计图的纵轴刻度。所有图表共用，避免一页按示例固定上限、另一页自适应。 */
data class ChartScale(
    val stepMillis: Long,
    val maxMillis: Long,
) {
    /** 含 0 与上限，例如 0/1/2/3 小时。 */
    val ticks: List<Long> = (0L..maxMillis step stepMillis).toList()

    fun fraction(valueMillis: Long): Float =
        (valueMillis.coerceIn(0L, maxMillis).toFloat() / maxMillis).coerceIn(0f, 1f)

    companion object {
        const val HOUR = 60 * 60_000L

        /** 数据为零时也返回一个步长，图表至少有一条上限线。 */
        fun of(values: Collection<Long>, stepMillis: Long): ChartScale {
            require(stepMillis > 0) { "step 必须为正" }
            val maximum = values.maxOrNull() ?: 0L
            val top = if (maximum == 0L) stepMillis else ceil(maximum.toDouble() / stepMillis).toLong() * stepMillis
            return ChartScale(stepMillis, top.coerceAtLeast(stepMillis))
        }

        fun hourlyDistribution(values: Collection<Long>) = of(values, HOUR)
        fun daily(values: Collection<Long>) = of(values, 2 * HOUR)
        fun yearly(values: Collection<Long>) = of(values, 40 * HOUR)
    }
}

/**
 * 周/月专注时段分布的归一化展示值（第二次改进 P12/P13）。
 * 只用于这两张分布图的展示；原始时长、饼图总时长与月/年折线仍用真实时长。
 */
object NormalizedDistribution {

    /**
     * 归一化到「每小时平均专注毫秒」：
     * - 普通小时柱：该小时段有效专注总毫秒 ÷ 纳入计算的自然日数；
     * - 凌晨合并柱（索引 0，覆盖 00:00–07:00）：总毫秒 ÷（自然日数 × 7）。
     * 返回 18 项，索引含义与 [com.personal.timestation.core.focus.IntervalSplitter] 一致。
     */
    fun hourlyMillis(buckets: LongArray, days: Int): List<Long> {
        if (days <= 0) return List(buckets.size) { 0L }
        return buckets.mapIndexed { index, raw ->
            val divisor = if (index == 0) days * 7L else days.toLong()
            raw / divisor
        }
    }

    /**
     * 纳入归一化分母的自然日数：范围与「今天」取交集后计数。
     * 历史完整周期按全部天数；当前周期从起点计至今天（今天算一个自然日）；
     * 完全在未来的周期天数为 0（不除零，沿用无记录呈现）。
     */
    fun countedDays(fromEpochDay: Long, toEpochDay: Long, todayEpochDay: Long): Int {
        val effectiveTo = minOf(toEpochDay, todayEpochDay)
        val days = effectiveTo - fromEpochDay + 1
        return if (days <= 0L) 0 else days.toInt()
    }
}

/** 横向窗口：月图约 7 天、年图 6 个月，窗口外靠图内滑动到达。 */
object ChartWindow {
    fun clampOffset(itemCount: Int, visibleCount: Int, requestedOffset: Int): Int {
        if (itemCount <= 0 || visibleCount <= 0) return 0
        return requestedOffset.coerceIn(0, (itemCount - visibleCount).coerceAtLeast(0))
    }

    fun <T> page(items: List<T>, visibleCount: Int, offset: Int): List<T> {
        if (items.isEmpty() || visibleCount <= 0) return emptyList()
        val start = clampOffset(items.size, visibleCount, offset)
        return items.subList(start, (start + visibleCount).coerceAtMost(items.size))
    }
}

/**
 * 热力图色阶：0 是无记录，1—4 按当月/当年最大时长的四等分。
 * 最大值本身是最高档；未来日期由界面直接画空白，不进入这个计算。
 */
object HeatmapScale {
    const val LEVELS = 4

    fun level(valueMillis: Long, maxMillis: Long): Int {
        if (valueMillis <= 0L || maxMillis <= 0L) return 0
        val step = maxMillis / LEVELS.toDouble()
        return ceil(valueMillis / step).toInt().coerceIn(1, LEVELS)
    }
}
