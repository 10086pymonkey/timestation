package com.personal.timestation.core.focus

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 左闭右开的毫秒区间。所有拆分、裁剪都用这一种表达，避免整点与午夜被计算两次。 */
data class TimeRange(val startMillis: Long, val endMillisExclusive: Long) {
    val durationMillis: Long get() = (endMillisExclusive - startMillis).coerceAtLeast(0L)

    fun clamp(fromMillis: Long, toMillisExclusive: Long): TimeRange? {
        val start = maxOf(startMillis, fromMillis)
        val end = minOf(endMillisExclusive, toMillisExclusive)
        return if (end > start) TimeRange(start, end) else null
    }
}

/** 某一天分到的毫秒数。epochDay 是本地自然日。 */
data class DaySlice(val epochDay: Long, val millis: Long)

/** 某一天分到的具体区间，供周时间轴定位色块（T47）；与 [DaySlice] 同源。 */
data class DayRange(val epochDay: Long, val range: TimeRange)

/**
 * 区间拆分。统计口径（PRD 11.1）：18 组小时段，最左一组是 00:00—07:00，其后 7—23 点
 * 每小时一组，最后一组是 23:00—24:00。先按完整会话通过 5 秒门槛，再拆分片段，
 * 因此跨午夜的短会话不会因为单日片段不足 5 秒被误丢。
 */
object IntervalSplitter {

    /** 18 组小时段的数量：凌晨合并组 + 7 点到 23 点各一组。 */
    const val BUCKET_COUNT = 18

    /** 小时 → 组号：0—6 点进最左组，7 点起依次 1…17。 */
    fun bucketOfHour(hourOfDay: Int): Int {
        require(hourOfDay in 0..23) { "hourOfDay 必须在 0—23：$hourOfDay" }
        return if (hourOfDay < 7) 0 else hourOfDay - 6
    }

    fun clip(ranges: List<TimeRange>, fromMillis: Long, toMillisExclusive: Long): List<TimeRange> =
        ranges.mapNotNull { it.clamp(fromMillis, toMillisExclusive) }

    /** 按本地自然日拆分，跨午夜时切成两段。 */
    fun splitByDay(ranges: List<TimeRange>, zone: ZoneId): List<DaySlice> =
        splitByDayRanges(ranges, zone).map { DaySlice(it.epochDay, it.range.durationMillis) }

    /** 按本地自然日拆分，保留区间本身（周视图要画出起止位置）。 */
    fun splitByDayRanges(ranges: List<TimeRange>, zone: ZoneId): List<DayRange> {
        val result = mutableListOf<DayRange>()
        for (range in ranges) {
            var cursor = range.startMillis
            while (cursor < range.endMillisExclusive) {
                val date = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
                val nextDayStart = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val end = minOf(range.endMillisExclusive, nextDayStart)
                if (end <= cursor) break
                result += DayRange(date.toEpochDay(), TimeRange(cursor, end))
                cursor = end
            }
        }
        return result
    }

    /** 按本地自然日汇总毫秒。 */
    fun millisPerDay(ranges: List<TimeRange>, zone: ZoneId): Map<Long, Long> =
        splitByDay(ranges, zone)
            .groupBy { it.epochDay }
            .mapValues { entry -> entry.value.sumOf { it.millis } }

    /** 18 组小时段分布；同一会话的多段区间会累加。 */
    fun hourlyBuckets(ranges: List<TimeRange>, zone: ZoneId): LongArray {
        val buckets = LongArray(BUCKET_COUNT)
        for (range in ranges) {
            var cursor = range.startMillis
            while (cursor < range.endMillisExclusive) {
                val zoned = Instant.ofEpochMilli(cursor).atZone(zone)
                val nextHour = zoned.truncatedTo(ChronoUnit.HOURS).plusHours(1)
                    .toInstant().toEpochMilli()
                val end = minOf(range.endMillisExclusive, nextHour)
                if (end <= cursor) break
                buckets[bucketOfHour(zoned.hour)] += end - cursor
                cursor = end
            }
        }
        return buckets
    }

    /** 按起始小时（0—23）汇总，供周视图与调试对照；与 18 组同源。 */
    fun millisPerHour(ranges: List<TimeRange>, zone: ZoneId): Map<Int, Long> {
        val result = mutableMapOf<Int, Long>()
        for (range in ranges) {
            var cursor = range.startMillis
            while (cursor < range.endMillisExclusive) {
                val zoned = Instant.ofEpochMilli(cursor).atZone(zone)
                val nextHour = zoned.truncatedTo(ChronoUnit.HOURS).plusHours(1)
                    .toInstant().toEpochMilli()
                val end = minOf(range.endMillisExclusive, nextHour)
                if (end <= cursor) break
                result[zoned.hour] = (result[zoned.hour] ?: 0L) + (end - cursor)
                cursor = end
            }
        }
        return result
    }
}
