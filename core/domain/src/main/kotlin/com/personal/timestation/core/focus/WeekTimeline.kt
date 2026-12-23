package com.personal.timestation.core.focus

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 会话未计入统计的原因（D11a）。时间轴仍然画出这些记录，但要用弱化样式，
 * 详情里直接说明原因，避免用户以为统计漏算。
 */
enum class InvalidReason {
    /** 没有关联任务，时长无处归属。 */
    UNLINKED_TASK,

    /** 实际专注不足 60 秒（PRD 9.3）。 */
    TOO_SHORT,
}

/**
 * 时间轴上的一块：某一次会话在**某一天**内的实际执行区间。
 * 一次会话可以产生多块——暂停/休息把片段切开；跨午夜按自然日切开（T45）。
 */
data class TimelineSlice(
    val sessionId: String,
    val taskId: String?,
    val title: String,
    val tagId: String?,
    /** 这块所属的本地自然日。 */
    val epochDay: Long,
    val startMillis: Long,
    val endMillisExclusive: Long,
    val valid: Boolean,
    /** valid 为 true 时为空。 */
    val invalidReason: InvalidReason?,
) {
    val durationMillis: Long get() = (endMillisExclusive - startMillis).coerceAtLeast(0L)

    /** 相对当天 00:00 的分钟偏移，界面乘每小时高度即得像素位置（T47）。 */
    fun startMinuteOfDay(zone: ZoneId = ZoneId.systemDefault()): Float {
        val dayStart = LocalDate.ofEpochDay(epochDay).atStartOfDay(zone).toInstant().toEpochMilli()
        return (startMillis - dayStart) / 60_000f
    }

    fun durationMinutes(): Float = durationMillis / 60_000f
}

object WeekTimeline {

    /** 低于这个时长的块在界面上不再写字（PRD 8.3「过短时只显示任务色块」）。 */
    const val MIN_LABELED_MINUTES = 20

    /**
     * 把已结算会话摊成按天的时间轴块。
     * - 只取片段与区间有交集的部分，越界部分裁掉；
     * - 无效会话默认也输出（D11a），调用方可关掉；
     * - 结果按（日期，开始时刻）排序，界面无需再排。
     */
    fun slices(
        records: List<FocusRecord>,
        range: FocusRange,
        zone: ZoneId,
        includeInvalid: Boolean = true,
    ): List<TimelineSlice> {
        val fromMillis = range.startMillis(zone)
        val toMillis = range.endMillisExclusive(zone)
        val result = mutableListOf<TimelineSlice>()
        for (record in records) {
            if (!record.valid && !includeInvalid) continue
            val reason = if (record.valid) {
                null
            } else {
                FocusValidityPolicy.invalidReason(record.taskId, record.effectiveMillis)
            }
            val clipped = IntervalSplitter.clip(record.segments, fromMillis, toMillis)
            if (clipped.isEmpty()) continue
            for (dayRange in IntervalSplitter.splitByDayRanges(clipped, zone)) {
                result += TimelineSlice(
                    sessionId = record.sessionId,
                    taskId = record.taskId,
                    title = record.title,
                    tagId = record.tagId,
                    epochDay = dayRange.epochDay,
                    startMillis = dayRange.range.startMillis,
                    endMillisExclusive = dayRange.range.endMillisExclusive,
                    valid = record.valid,
                    invalidReason = reason,
                )
            }
        }
        return result.sortedWith(compareBy({ it.epochDay }, { it.startMillis }))
    }

    /** 一天里同一会话的相邻片段不应被合并：暂停本身就是信息。 */
    fun byDay(slices: List<TimelineSlice>): Map<Long, List<TimelineSlice>> = slices.groupBy { it.epochDay }

    /** 该周被记录覆盖到的自然日（用于"这一周没有记录"的空态判断）。 */
    fun daysWithRecords(slices: List<TimelineSlice>): Set<Long> = slices.map { it.epochDay }.toSet()

    /** 详情里显示的时刻文本，例如 09:05。 */
    fun clockText(millis: Long, zone: ZoneId): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
        return "%02d:%02d".format(time.hour, time.minute)
    }
}
