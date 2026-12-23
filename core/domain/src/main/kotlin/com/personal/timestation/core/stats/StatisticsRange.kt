package com.personal.timestation.core.stats

import java.time.LocalDate

enum class StatisticsPreset(val menuLabel: String, val rangeLabel: String = menuLabel) {
    WEEK("近7天", "近七天"),
    DAYS_30("近30天"),
    MONTHS_3("近3个月"),
    HALF_YEAR("近半年"),
    YEAR("近一年"),
}

sealed interface StatisticsRange {
    data object Default : StatisticsRange
    data class Recent(val preset: StatisticsPreset) : StatisticsRange
    data class Custom(val start: LocalDate, val end: LocalDate) : StatisticsRange {
        val dates get() = minOf(start, end)..maxOf(start, end)
    }

    val label: String?
        get() = when (this) {
            Default -> null
            is Recent -> preset.rangeLabel
            is Custom -> "${dates.start}到${dates.endInclusive}"
        }

    fun resolve(today: LocalDate, first: LocalDate? = null): ClosedRange<LocalDate>? = when (this) {
        Default -> first?.takeUnless { it.isAfter(today) }?.let { it..today }
        is Custom -> dates
        is Recent -> {
            val start = when (preset) {
                StatisticsPreset.WEEK -> today.minusDays(6)
                StatisticsPreset.DAYS_30 -> today.minusDays(29)
                StatisticsPreset.MONTHS_3 -> today.minusMonths(3).plusDays(1)
                StatisticsPreset.HALF_YEAR -> today.minusMonths(6).plusDays(1)
                StatisticsPreset.YEAR -> today.minusYears(1).plusDays(1)
            }
            start..today
        }
    }
}
