package com.personal.timestation.ui.stats

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** 时长统一"小时/分钟"，不显示大数字总分钟（PRD 第 10 节）。 */
fun formatDuration(millis: Long): String {
    val totalMinutes = millis / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}小时${minutes}分钟"
        hours > 0 -> "${hours}小时"
        minutes > 0 -> "${minutes}分钟"
        else -> "0分钟"
    }
}

private val dayFormatter = DateTimeFormatter.ofPattern("M月d日")
private val monthFormatter = DateTimeFormatter.ofPattern("yyyy年M月")

fun formatDay(date: LocalDate): String = date.format(dayFormatter)

fun formatMonth(month: YearMonth): String = month.format(monthFormatter)

fun formatYear(year: Int): String = "${year}年"

/** 事件统计明细行右列：204小时23分 这种两行排布由界面控制，这里给单行文本。 */
fun formatDurationCompact(millis: Long): String {
    if (millis <= 0) return "—"
    val hours = millis / ChartHour
    val minutes = (millis % ChartHour) / 60_000
    return when {
        hours > 0 && minutes > 0 -> "${hours}小时${minutes}分"
        hours > 0 -> "${hours}小时"
        else -> "${minutes}分"
    }
}

const val ChartHour = 60 * 60_000L
