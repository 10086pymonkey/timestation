package com.personal.timestation.core.focus

import java.time.LocalDate
import java.time.ZoneId

/**
 * 一次已结算会话的统计输入。片段是实际运行区间（暂停/休息不在其中），
 * valid 是结算时按「关联任务 + 满 5 秒」固化下来的结果。
 */
data class FocusRecord(
    val sessionId: String,
    val taskId: String?,
    val title: String,
    val tagId: String?,
    val valid: Boolean,
    /** 次数归属日：开始时那天的本地日期（D08）。 */
    val attributionEpochDay: Long,
    val effectiveMillis: Long,
    val segments: List<TimeRange>,
)

/** 统计范围，按本地自然日闭区间。 */
data class FocusRange(val fromEpochDay: Long, val toEpochDay: Long) {

    val dayCount: Int get() = (toEpochDay - fromEpochDay + 1).coerceAtLeast(0L).toInt()

    fun contains(epochDay: Long): Boolean = epochDay in fromEpochDay..toEpochDay

    /** 左闭右开的毫秒边界，跨时区/夏令时也按该时区的午夜取整。 */
    fun startMillis(zone: ZoneId): Long =
        LocalDate.ofEpochDay(fromEpochDay).atStartOfDay(zone).toInstant().toEpochMilli()

    fun endMillisExclusive(zone: ZoneId): Long =
        LocalDate.ofEpochDay(toEpochDay + 1).atStartOfDay(zone).toInstant().toEpochMilli()

    companion object {
        fun of(from: LocalDate, to: LocalDate): FocusRange =
            FocusRange(from.toEpochDay(), to.toEpochDay())
    }
}

data class DayFocusStat(val epochDay: Long, val millis: Long, val count: Int)

data class TaskFocusStat(
    val taskId: String,
    val title: String,
    val tagId: String?,
    val totalMillis: Long,
    /** 该任务在范围内有有效专注的自然日数。 */
    val days: Int,
    /** 归属日落在范围内的会话次数。 */
    val sessionCount: Int,
)

/** tagId 为空表示「未分类」（标签被删除后的历史也归到这里）。 */
data class TagFocusStat(val tagId: String?, val totalMillis: Long, val days: Int)

data class FocusStatistics(
    val totalMillis: Long,
    val sessionCount: Int,
    val activeDays: Int,
    val averagePerDayMillis: Long,
    /** 18 组小时段，索引含义见 [IntervalSplitter.bucketOfHour]。 */
    val hourlyBuckets: LongArray,
    val perDay: List<DayFocusStat>,
    val perTask: List<TaskFocusStat>,
    val perTag: List<TagFocusStat>,
) {
    fun dayStat(epochDay: Long): DayFocusStat =
        perDay.firstOrNull { it.epochDay == epochDay }
            ?: DayFocusStat(epochDay, 0L, 0)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FocusStatistics) return false
        return totalMillis == other.totalMillis &&
            sessionCount == other.sessionCount &&
            activeDays == other.activeDays &&
            averagePerDayMillis == other.averagePerDayMillis &&
            hourlyBuckets.contentEquals(other.hourlyBuckets) &&
            perDay == other.perDay &&
            perTask == other.perTask &&
            perTag == other.perTag
    }

    override fun hashCode(): Int {
        var result = totalMillis.hashCode()
        result = 31 * result + sessionCount
        result = 31 * result + activeDays
        result = 31 * result + averagePerDayMillis.hashCode()
        result = 31 * result + hourlyBuckets.contentHashCode()
        result = 31 * result + perDay.hashCode()
        result = 31 * result + perTask.hashCode()
        result = 31 * result + perTag.hashCode()
        return result
    }
}

/** 有效记录判定（第二次改进 P1）：必须关联任务且实际专注满 5 秒，提前结束同样按此判定。 */
object FocusValidityPolicy {

    const val MIN_EFFECTIVE_MILLIS = 5_000L

    fun isValid(taskId: String?, effectiveMillis: Long): Boolean =
        taskId != null && effectiveMillis >= MIN_EFFECTIVE_MILLIS

    /** 不计入统计的具体原因；有效记录返回 null。未关联优先于时长不足。 */
    fun invalidReason(taskId: String?, effectiveMillis: Long): InvalidReason? = when {
        taskId == null -> InvalidReason.UNLINKED_TASK
        effectiveMillis < MIN_EFFECTIVE_MILLIS -> InvalidReason.TOO_SHORT
        else -> null
    }
}

/** 累计天数去重：计时任务看有效记录日，非计时任务看完成归属日，同任务同日只算一次。 */
object AttendanceCalculator {

    fun distinctDays(vararg daySets: Collection<Long>): Int =
        daySets.flatMap { it }.toSet().size
}

/**
 * 统一统计入口（T43）。所有页面都调这里，不允许各自累加：
 * - 次数按归属日（开始那天）计，一次跨午夜只算一次；
 * - 时长按片段与自然日的交集拆分，两天各得实际部分；
 * - 只统计 valid 的记录，未关联或不足 5 秒的会话不进入任何数字。
 */
object StatisticsCalculator {

    fun calculate(
        records: List<FocusRecord>,
        range: FocusRange,
        zone: ZoneId,
    ): FocusStatistics {
        val validRecords = records.filter { it.valid }
        val startMillis = range.startMillis(zone)
        val endMillis = range.endMillisExclusive(zone)

        val perDayMillis = mutableMapOf<Long, Long>()
        val perDayCount = mutableMapOf<Long, Int>()
        val perTaskMillis = mutableMapOf<String, Long>()
        val perTaskDays = mutableMapOf<String, MutableSet<Long>>()
        val perTaskCount = mutableMapOf<String, Int>()
        val meta = mutableMapOf<String, FocusRecord>()
        val perTagMillis = mutableMapOf<String?, Long>()
        val perTagDays = mutableMapOf<String?, MutableSet<Long>>()
        var totalMillis = 0L
        var sessionCount = 0

        for (record in validRecords) {
            val clipped = IntervalSplitter.clip(record.segments, startMillis, endMillis)
            val millisByDay = IntervalSplitter.millisPerDay(clipped, zone)
            if (millisByDay.isNotEmpty()) {
                for ((epochDay, millis) in millisByDay) {
                    perDayMillis[epochDay] = (perDayMillis[epochDay] ?: 0L) + millis
                    totalMillis += millis
                    record.taskId?.let { taskId ->
                        perTaskMillis[taskId] = (perTaskMillis[taskId] ?: 0L) + millis
                        perTaskDays.getOrPut(taskId) { mutableSetOf() }.add(epochDay)
                        meta[taskId] = record
                    }
                    perTagMillis[record.tagId] = (perTagMillis[record.tagId] ?: 0L) + millis
                    perTagDays.getOrPut(record.tagId) { mutableSetOf() }.add(epochDay)
                }
            }
            if (range.contains(record.attributionEpochDay)) {
                sessionCount++
                perDayCount[record.attributionEpochDay] = (perDayCount[record.attributionEpochDay] ?: 0) + 1
                record.taskId?.let { taskId ->
                    perTaskCount[taskId] = (perTaskCount[taskId] ?: 0) + 1
                }
            }
        }

        val perDay = (range.fromEpochDay..range.toEpochDay).map { day ->
            DayFocusStat(day, perDayMillis[day] ?: 0L, perDayCount[day] ?: 0)
        }
        val activeDays = perDayMillis.keys.union(perDayCount.keys).size
        val average = if (range.dayCount > 0) totalMillis / range.dayCount else 0L

        val perTask = perTaskMillis.map { (taskId, millis) ->
            val record = meta[taskId]
            TaskFocusStat(
                taskId = taskId,
                title = record?.title.orEmpty(),
                tagId = record?.tagId,
                totalMillis = millis,
                days = perTaskDays[taskId]?.size ?: 0,
                sessionCount = perTaskCount[taskId] ?: 0,
            )
        }.sortedWith(compareByDescending<TaskFocusStat> { it.totalMillis }.thenBy { it.title })

        val perTag = perTagMillis.map { (tagId, millis) ->
            TagFocusStat(tagId, millis, perTagDays[tagId]?.size ?: 0)
        }.sortedByDescending { it.totalMillis }

        return FocusStatistics(
            totalMillis = totalMillis,
            sessionCount = sessionCount,
            activeDays = activeDays,
            averagePerDayMillis = average,
            hourlyBuckets = IntervalSplitter.hourlyBuckets(
                IntervalSplitter.clip(validRecords.flatMap { it.segments }, startMillis, endMillis),
                zone,
            ),
            perDay = perDay,
            perTask = perTask,
            perTag = perTag,
        )
    }
}
