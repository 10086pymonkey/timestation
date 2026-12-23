package com.personal.timestation.data.repository

import com.personal.timestation.core.focus.FocusRange
import com.personal.timestation.core.focus.FocusRecord
import com.personal.timestation.core.focus.FocusStatistics
import com.personal.timestation.core.focus.StatisticsCalculator
import com.personal.timestation.core.focus.TimeRange
import com.personal.timestation.core.focus.TimelineSlice
import com.personal.timestation.core.focus.WeekTimeline
import com.personal.timestation.data.local.FocusDao
import com.personal.timestation.data.local.FocusSessionEntity
import com.personal.timestation.data.local.TaskDao
import com.personal.timestation.timer.FocusTaskOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 专注记录的读取边界。所有页面共用同一份口径（T43）：
 * 只统计已结束、且结算时判定为有效的会话；标题与标签取当前生效版本（T19）。
 */
class FocusRepository(
    private val focusDao: FocusDao,
    private val taskDao: TaskDao,
) {

    suspend fun statistics(
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): FocusStatistics = statisticsFor(null, from, to, zone)

    suspend fun statisticsForTask(
        taskId: String,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): FocusStatistics = statisticsFor(taskId, from, to, zone)

    private suspend fun statisticsFor(
        taskId: String?,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId,
    ): FocusStatistics = statisticsFiltered(taskId, null, from, to, zone)

    /** 标签详情：只统计当前版本仍属于该标签的任务；null 表示未分类。 */
    suspend fun statisticsForTag(
        tagId: String?,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): FocusStatistics = statisticsFiltered(null, tagId, from, to, zone, filterByTag = true)

    private suspend fun statisticsFiltered(
        taskId: String?,
        tagId: String?,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId,
        filterByTag: Boolean = false,
    ): FocusStatistics {
        val range = FocusRange.of(from, to)
        val sessions = if (taskId == null) {
            focusDao.finishedInRange(
                fromEpochDay = range.fromEpochDay,
                toEpochDay = range.toEpochDay,
                fromMillis = range.startMillis(zone),
                toMillis = range.endMillisExclusive(zone),
            )
        } else {
            focusDao.finishedForTask(taskId).filter { it.isInside(range, zone) }
        }
        val records = toRecords(sessions).filter { !filterByTag || it.tagId == tagId }
        return StatisticsCalculator.calculate(records, range, zone)
    }

    /** 复盘累计范围的起点：第一条有效记录的开始日期。 */
    suspend fun firstValidDate(): LocalDate? {
        val first = focusDao.firstValidStartedAt() ?: return null
        return Instant.ofEpochMilli(first).atZone(ZoneId.systemDefault()).toLocalDate()
    }

    /** 删除任务后仍能按 taskId 取到历史时长（AC-28）。 */
    suspend fun totalForTask(taskId: String): Long = focusDao.totalMillisForTask(taskId)

    /** 任务详情页用：该任务全部有效记录摊成的每日时长与 18 组分布。 */
    suspend fun taskStatistics(taskId: String, from: LocalDate, to: LocalDate): FocusStatistics =
        statisticsForTask(taskId, from, to)

    suspend fun segments(sessionId: String): List<TimeRange> =
        focusDao.segmentsOf(sessionId).map { TimeRange(it.startEpochMillis, it.endEpochMillis) }

    /**
     * 一周纵览的绘制数据（T45）：按片段切开、按自然日切开，
     * 无效会话保留并带原因（D11a），运行中的会话没有片段因此不会出现。
     */
    suspend fun weekTimeline(
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TimelineSlice> {
        val range = FocusRange.of(from, to)
        val sessions = focusDao.finishedInRange(
            fromEpochDay = range.fromEpochDay,
            toEpochDay = range.toEpochDay,
            fromMillis = range.startMillis(zone),
            toMillis = range.endMillisExclusive(zone),
        )
        return WeekTimeline.slices(toRecords(sessions), range, zone)
    }

    /** 时间轴刷新信号；界面把它当"有新记录/记录被删"的通知。 */
    fun observeSessionCount(): Flow<Int> = focusDao.observeSessionCount()

    fun observeActiveTaskOptions(today: LocalDate = LocalDate.now()): Flow<List<FocusTaskOption>> =
        taskDao.observeFocusTaskOptions(today.toEpochDay()).map { rows ->
            rows.map {
                FocusTaskOption(
                    taskId = it.taskId,
                    title = it.title,
                    colorArgb = it.colorArgb,
                    tagId = it.tagId,
                    timerMode = it.timerMode,
                    timerTargetMinutes = it.timerTargetMinutes,
                )
            }
        }

    private suspend fun toRecords(sessions: List<FocusSessionEntity>): List<FocusRecord> {
        if (sessions.isEmpty()) return emptyList()
        // SQLite 的语句变量上限是 999（Android 实测），历史记录多时必须分批查，
        // 否则一次性 `IN (?,?…)` 会直接抛 "too many SQL variables" 并崩溃（M8 大数据量回归发现）。
        val segmentsBySession = sessions.map { it.id }
            .chunked(SEGMENT_QUERY_BATCH)
            .flatMap { ids -> focusDao.segmentsOf(ids) }
            .groupBy { it.sessionId }
        val versions = sessions.mapNotNull { it.taskId }
            .distinct()
            .mapNotNull { taskId -> taskDao.currentVersion(taskId) }
            .associateBy { it.taskId }
        return sessions.map { session ->
            val version = session.taskId?.let { versions[it] }
            FocusRecord(
                sessionId = session.id,
                taskId = session.taskId,
                title = version?.title ?: session.taskTitleSnapshot ?: "未命名任务",
                tagId = version?.tagId,
                valid = session.valid,
                attributionEpochDay = session.attributionEpochDay,
                effectiveMillis = session.effectiveMillis,
                segments = (segmentsBySession[session.id] ?: emptyList())
                    .map { TimeRange(it.startEpochMillis, it.endEpochMillis) },
            )
        }
    }

    private fun FocusSessionEntity.isInside(range: FocusRange, zone: ZoneId): Boolean {
        if (attributionEpochDay in range.fromEpochDay..range.toEpochDay) return true
        val start = range.startMillis(zone)
        val end = range.endMillisExclusive(zone)
        val ended = endedAtEpochMillis ?: return false
        return ended > start && startedAtEpochMillis < end
    }

    private companion object {
        /** 单次 IN 查询的安全批大小，远低于 SQLite 999 个变量上限。 */
        const val SEGMENT_QUERY_BATCH = 400
    }
}
