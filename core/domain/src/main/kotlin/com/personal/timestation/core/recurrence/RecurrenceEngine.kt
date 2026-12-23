package com.personal.timestation.core.recurrence

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 五类重复规则的类型常量。与库表 `recurrence_rules.type` 取值一致。
 */
object RecurrenceTypes {
    const val DAILY = "DAILY"
    const val WEEKLY_DAYS = "WEEKLY_DAYS"
    const val MONTHLY_DAYS = "MONTHLY_DAYS"
    const val INTERVAL_DAYS = "INTERVAL_DAYS"
    const val DAILY_SKIP_HOLIDAYS = "DAILY_SKIP_HOLIDAYS"

    val ALL = listOf(DAILY, WEEKLY_DAYS, MONTHLY_DAYS, INTERVAL_DAYS, DAILY_SKIP_HOLIDAYS)
}

/**
 * 重复规则的值对象。
 *
 * 约定：
 * - `anchorEpochDay` 是重复的起点，也是"每隔几天"的计数基准；早于它的日期不生成。
 * - `planEndEpochDay` 是**闭区间**截止日：截止当天仍生成，之后停止（PRD 6.3）。
 * - `effectiveFrom/To` 用于"本次及以后"的规则拆分，与计划截止日相互独立。
 * - `weekdaysMask` bit0=周一 … bit6=周日。
 */
data class RecurrenceRule(
    val type: String,
    val anchorEpochDay: Long,
    val intervalDays: Int? = null,
    val weekdaysMask: Int? = null,
    val monthDaysCsv: String? = null,
    val planEndEpochDay: Long? = null,
    val effectiveFromEpochDay: Long = anchorEpochDay,
    val effectiveToEpochDay: Long? = null,
) {
    /** 周一=bit0 … 周日=bit6。 */
    fun includesWeekday(day: DayOfWeek): Boolean {
        val bit = day.value - 1
        return ((weekdaysMask ?: 0) shr bit) and 1 == 1
    }

    fun monthDays(): Set<Int> = parseMonthDays(monthDaysCsv)

    companion object {
        fun parseMonthDays(csv: String?): Set<Int> =
            csv.orEmpty()
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..31 }
                .toSortedSet()
    }
}

/**
 * 重复展开。纯函数：不读时钟、不碰数据库，工作日判断由调用方注入，
 * 因此可以用固定日历复现任意结果（M3 的通过门槛）。
 */
object RecurrenceEngine {

    /**
     * 展开 [fromEpochDay]（含）到 [toEpochDay]（含）之间应生成实例的日期。
     * 返回升序列表；调用方负责落库时按 (taskId, originEpochDay) 去重。
     */
    fun expand(
        rule: RecurrenceRule,
        fromEpochDay: Long,
        toEpochDay: Long,
        isWorkday: (Long) -> Boolean,
    ): List<Long> {
        var start = maxOf(fromEpochDay, rule.effectiveFromEpochDay, rule.anchorEpochDay)
        var end = minOf(toEpochDay, rule.effectiveToEpochDay ?: Long.MAX_VALUE)
        rule.planEndEpochDay?.let { end = minOf(end, it) }
        if (start > end) return emptyList()

        return when (rule.type) {
            RecurrenceTypes.DAILY -> daysBetween(start, end)

            RecurrenceTypes.WEEKLY_DAYS -> {
                // 掩码为空属于脏数据，退化为"与起点同一个星期几"，避免规则静默失效。
                val mask = rule.weekdaysMask ?: 0
                if (mask == 0) {
                    val weekday = LocalDate.ofEpochDay(rule.anchorEpochDay).dayOfWeek
                    daysBetween(start, end).filter {
                        LocalDate.ofEpochDay(it).dayOfWeek == weekday
                    }
                } else {
                    daysBetween(start, end).filter { rule.includesWeekday(LocalDate.ofEpochDay(it).dayOfWeek) }
                }
            }

            RecurrenceTypes.MONTHLY_DAYS -> {
                val days = rule.monthDays()
                if (days.isEmpty()) return emptyList()
                // 当月没有这一天（如 4 月没有 31 日）自然跳过，不补到最后一天。
                daysBetween(start, end).filter {
                    LocalDate.ofEpochDay(it).dayOfMonth in days
                }
            }

            RecurrenceTypes.INTERVAL_DAYS -> {
                val interval = (rule.intervalDays ?: 0).coerceAtLeast(1)
                daysBetween(start, end).filter { (it - rule.anchorEpochDay) % interval == 0L }
            }

            RecurrenceTypes.DAILY_SKIP_HOLIDAYS -> daysBetween(start, end).filter(isWorkday)

            else -> emptyList()
        }
    }

    /** 下一个应生成日（含 [afterEpochDay] 当天），找不到返回 null。 */
    fun nextOnOrAfter(
        rule: RecurrenceRule,
        afterEpochDay: Long,
        isWorkday: (Long) -> Boolean,
        lookAheadDays: Int = 400,
    ): Long? = expand(rule, afterEpochDay, afterEpochDay + lookAheadDays, isWorkday).firstOrNull()

    private fun daysBetween(fromEpochDay: Long, toEpochDay: Long): List<Long> {
        if (toEpochDay < fromEpochDay) return emptyList()
        val size = (toEpochDay - fromEpochDay + 1).toInt()
        return List(size) { fromEpochDay + it }
    }
}

/** 规则的中文摘要，卡片与设置行共用，避免两处文案漂移。 */
fun RecurrenceRule.summary(): String = when (type) {
    RecurrenceTypes.DAILY -> "每天"
    RecurrenceTypes.WEEKLY_DAYS -> {
        val names = listOf("一", "二", "三", "四", "五", "六", "日")
        val picked = names.filterIndexed { index, _ -> ((weekdaysMask ?: 0) shr index) and 1 == 1 }
        if (picked.isEmpty()) "每周" else "每周${picked.joinToString("、")}"
    }

    RecurrenceTypes.MONTHLY_DAYS -> {
        val days = monthDays()
        if (days.isEmpty()) "每月" else "每月${days.joinToString("、")}日"
    }

    RecurrenceTypes.INTERVAL_DAYS -> "每隔${(intervalDays ?: 1).coerceAtLeast(1)}天"
    RecurrenceTypes.DAILY_SKIP_HOLIDAYS -> "每天，跳过节假日"
    else -> "重复"
}
