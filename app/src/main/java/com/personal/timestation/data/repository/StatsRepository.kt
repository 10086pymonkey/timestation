package com.personal.timestation.data.repository

import com.personal.timestation.core.stats.EventStatItem
import com.personal.timestation.data.local.CompletionDao
import com.personal.timestation.data.local.TagDao
import com.personal.timestation.data.local.TaskDao
import com.personal.timestation.data.local.TaskVersionEntity
import com.personal.timestation.data.local.TimerMode
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import com.personal.timestation.core.stats.StatisticsRange

/** 事件统计行：领域层负责排序，颜色只用于界面展示。 */
data class EventStatRow(
    val item: EventStatItem,
    val colorArgb: Int?,
)

/**
 * 统计页的读模型组装。专注时长来自统一引擎，非计时完成天数来自完成记录，
 * 两条来源按 taskId 合并，不会给非计时任务虚构时长。
 */
class StatsRepository(
    private val focusRepository: FocusRepository,
    private val taskDao: TaskDao,
    private val completionDao: CompletionDao,
    private val tagDao: TagDao,
) {

    suspend fun eventRows(
        range: StatisticsRange = StatisticsRange.Default,
        today: LocalDate = LocalDate.now(),
    ): List<EventStatRow> {
        val first = if (range == StatisticsRange.Default) {
            taskDao.firstCreatedAt()?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        } else null
        val dates = range.resolve(today, first) ?: return emptyList()
        val from = dates.start
        val to = dates.endInclusive
        val versions = taskDao.allCurrentVersions()
        val deletedTaskIds = taskDao.deletedTaskIds().toHashSet()
        val tags = tagDao.all().associateBy { it.id }
        val completionDays = completionDao.completedDaysByTask(from.toEpochDay(), to.toEpochDay()).associate { it.taskId to it.days }

        val focusByTask = focusRepository.statistics(from, to).perTask.associateBy { it.taskId }

        return versions.mapNotNull { version ->
            val focus = focusByTask[version.taskId]
            val days = completionDays[version.taskId] ?: 0
            val focusDays = focus?.days ?: 0
            val millis = focus?.totalMillis ?: 0L
            // 没有任何记录的任务不进事件统计，避免空表被零值淹没。
            if (days == 0 && focusDays == 0 && millis == 0L) return@mapNotNull null
            EventStatRow(
                item = EventStatItem(
                    taskId = version.taskId,
                    title = version.title,
                    tagId = version.tagId,
                    tagName = version.tagId?.let { tags[it]?.name },
                    timed = version.timerMode != TimerMode.NONE,
                    days = if (version.timerMode == TimerMode.NONE) days else focusDays,
                    millis = millis,
                    isDeleted = version.taskId in deletedTaskIds,
                ),
                colorArgb = version.colorArgb,
            )
        }
    }

    suspend fun taskVersions(): List<TaskVersionEntity> = taskDao.allCurrentVersions()

    suspend fun tagNames(): Map<String, String> = tagDao.all().associate { it.id to it.name }

    suspend fun completedDays(taskId: String): Int = completionDao.distinctCompletedDays(taskId)
}
