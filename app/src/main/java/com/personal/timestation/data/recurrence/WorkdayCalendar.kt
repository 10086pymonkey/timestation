package com.personal.timestation.data.recurrence

import com.personal.timestation.data.local.HolidayDayEntity
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 工作日判定快照。重复生成与月历展示读同一份快照，避免两处口径不一致（AC-30）。
 *
 * `coveredYears` 只包含真正拿到数据的年份；某年不在其中时，该年只能按周末判断，
 * 界面必须显式提示"当年安排未公布"，不能假装已经知道调休。
 */
class WorkdayCalendar(
    private val days: Map<Long, HolidayDayEntity>,
    val coveredYears: Set<Int>,
) {

    fun isWorkday(epochDay: Long): Boolean {
        days[epochDay]?.let { return it.isWorkday }
        return !isWeekend(epochDay)
    }

    fun holidayName(epochDay: Long): String? = days[epochDay]?.name

    /** 该日是否为"被调休成工作日的周末"，月历上要标"班"。 */
    fun isMakeUpWorkday(epochDay: Long): Boolean =
        days[epochDay]?.isWorkday == true && isWeekend(epochDay)

    /** 法定放假（不是普通周末）。 */
    fun isStatutoryHoliday(epochDay: Long): Boolean = days[epochDay]?.isWorkday == false

    fun hasDataFor(epochDay: Long): Boolean = coveredYears.contains(yearOf(epochDay))

    companion object {
        fun yearOf(epochDay: Long): Int = LocalDate.ofEpochDay(epochDay).year

        fun isWeekend(epochDay: Long): Boolean {
            val dow = LocalDate.ofEpochDay(epochDay).dayOfWeek
            return dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY
        }

        val EMPTY = WorkdayCalendar(emptyMap(), emptySet())
    }
}
