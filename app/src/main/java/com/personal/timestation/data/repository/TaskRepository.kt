package com.personal.timestation.data.repository

import com.personal.timestation.core.recurrence.RecurrenceTypes
import com.personal.timestation.data.local.CompletionDao
import com.personal.timestation.data.local.CompletionRecordEntity
import com.personal.timestation.data.local.DayTaskRow
import com.personal.timestation.data.local.OccurrenceOverrideEntity
import com.personal.timestation.data.local.RecurrenceRuleEntity
import com.personal.timestation.data.local.ReminderDao
import com.personal.timestation.data.local.TagDao
import com.personal.timestation.data.local.TagEntity
import com.personal.timestation.data.local.TaskDao
import com.personal.timestation.data.local.TaskEntity
import com.personal.timestation.data.local.TaskOccurrenceEntity
import com.personal.timestation.data.local.TaskVersionEntity
import com.personal.timestation.model.TaskCard
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 安排方式：具体日期或待办（不安排日期）。 */
sealed interface TaskSchedule {
    data class OnDate(val date: LocalDate) : TaskSchedule
    data object Inbox : TaskSchedule
}

/** 重复规则草稿。实例展开由 RecurrenceMaterializer 负责。 */
data class RepeatSpec(
    val type: String,
    val intervalDays: Int? = null,
    val weekdaysMask: Int? = null,
    val monthDaysCsv: String? = null,
)

/** 编辑任务时从库里补出来的信息。 */
data class EditorExtras(
    val repeat: RepeatSpec? = null,
    val planEndEpochDay: Long? = null,
    val reminderMinuteOfDay: Int? = null,
    val isRecurring: Boolean = false,
    val dueEpochDay: Long? = null,
)

data class TaskDraft(
    val title: String,
    val description: String?,
    val colorArgb: Int?,
    val tagId: String?,
    val timerMode: String,
    val timerTargetMinutes: Int?,
    val schedule: TaskSchedule,
    val repeat: RepeatSpec?,
    val planEndEpochDay: Long?,
    val reminderMinuteOfDay: Int? = null,
    /** 任务截止日；与安排日期、重复计划截止日互不替代。 */
    val dueEpochDay: Long? = null,
)

/**
 * 修改/删除重复任务的作用范围（PRD 6.3）。
 * 非重复任务只有"这一次"，界面上不出现选择。
 */
enum class EditScope { THIS_ONLY, THIS_AND_FUTURE }

data class CreatedTask(val taskId: String, val occurrenceId: String)

/**
 * 任务读写边界。UI 不直接接触 DAO 或 SQL。
 */
class TaskRepository(
    private val taskDao: TaskDao,
    private val completionDao: CompletionDao,
    private val tagDao: TagDao,
    private val reminderDao: ReminderDao,
) {

    fun observeDay(day: LocalDate): Flow<List<TaskCard>> =
        taskDao.observeDay(day.toEpochDay()).map { rows -> rows.map { it.toCard() } }

    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<TaskCard>> =
        taskDao.observeRange(from.toEpochDay(), to.toEpochDay()).map { rows -> rows.map { it.toCard() } }

    fun observeTodos(): Flow<List<TaskCard>> =
        taskDao.observeTodos().map { rows -> rows.map { it.toCard() } }

    fun observeTags(): Flow<List<TagEntity>> = tagDao.observeActive()

    suspend fun createTask(draft: TaskDraft): CreatedTask {
        val now = System.currentTimeMillis()
        val taskId = UUID.randomUUID().toString()
        val today = LocalDate.now()

        taskDao.insertTask(TaskEntity(id = taskId, createdAtEpochMillis = now))

        taskDao.insertVersion(
            TaskVersionEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                title = draft.title,
                description = draft.description,
                colorArgb = draft.colorArgb,
                tagId = draft.tagId,
                timerMode = draft.timerMode,
                timerTargetMinutes = draft.timerTargetMinutes,
                reminderMinuteOfDay = draft.reminderMinuteOfDay,
                // 独立截止字段不再作为展示来源；只有重复任务的计划结束日有效（第三次改进 §10）。
                dueEpochDay = null,
                effectiveFromEpochDay = today.toEpochDay(),
            )
        )

        var ruleId: String? = null
        val repeat = draft.repeat
        if (repeat != null) {
            ruleId = UUID.randomUUID().toString()
            taskDao.insertRule(
                RecurrenceRuleEntity(
                    id = ruleId,
                    taskId = taskId,
                    type = repeat.type,
                    intervalDays = repeat.intervalDays,
                    weekdaysMask = repeat.weekdaysMask,
                    monthDaysCsv = repeat.monthDaysCsv,
                    anchorEpochDay = (draft.schedule as? TaskSchedule.OnDate)?.date?.toEpochDay()
                        ?: today.toEpochDay(),
                    planEndEpochDay = draft.planEndEpochDay,
                    effectiveFromEpochDay = today.toEpochDay(),
                )
            )
        }

        val scheduled = when (val schedule = draft.schedule) {
            is TaskSchedule.OnDate -> schedule.date
            TaskSchedule.Inbox -> null
        }
        val originDay = scheduled ?: today
        val occurrenceId = UUID.randomUUID().toString()
        taskDao.insertOccurrence(
            TaskOccurrenceEntity(
                id = occurrenceId,
                taskId = taskId,
                ruleId = ruleId,
                originEpochDay = originDay.toEpochDay(),
                scheduledEpochDay = scheduled?.toEpochDay(),
                sortOrder = scheduled?.let { taskDao.maxSortOrder(it.toEpochDay()) + 1 } ?: 0,
                createdAtEpochMillis = now,
            )
        )
        return CreatedTask(taskId, occurrenceId)
    }

    /**
     * 保存编辑。
     *
     * - [EditScope.THIS_ONLY]：只写这一天的覆盖，任务身份不变，累计统计连续；
     * - [EditScope.THIS_AND_FUTURE]：改任务当前版本；规则参数变化时把旧规则停在前一天，
     *   从这一天起新建规则，并清掉未来未完成的旧实例，让新规则重新生成。
     *
     * 两种范围都不动已完成的历史实例（PRD 6.3）。
     */
    suspend fun updateTask(
        taskId: String,
        occurrenceId: String,
        draft: TaskDraft,
        scope: EditScope = EditScope.THIS_AND_FUTURE,
    ) {
        val occurrence = taskDao.occurrenceById(occurrenceId) ?: return
        val scheduled = when (val schedule = draft.schedule) {
            is TaskSchedule.OnDate -> schedule.date
            TaskSchedule.Inbox -> null
        }

        if (scope == EditScope.THIS_ONLY) {
            taskDao.upsertOverride(
                OccurrenceOverrideEntity(
                    occurrenceId = occurrenceId,
                    title = draft.title,
                    description = draft.description,
                    colorArgb = draft.colorArgb,
                    tagId = draft.tagId,
                    timerMode = draft.timerMode,
                    timerTargetMinutes = draft.timerTargetMinutes,
                    createdAtEpochMillis = System.currentTimeMillis(),
                )
            )
            if (occurrence.scheduledEpochDay != scheduled?.toEpochDay()) {
                taskDao.setSchedule(occurrenceId, scheduled?.toEpochDay())
            }
            return
        }

        val version = taskDao.currentVersion(taskId) ?: return
        taskDao.updateVersion(
            version.copy(
                title = draft.title,
                description = draft.description,
                colorArgb = draft.colorArgb,
                tagId = draft.tagId,
                timerMode = draft.timerMode,
                timerTargetMinutes = draft.timerTargetMinutes,
                reminderMinuteOfDay = draft.reminderMinuteOfDay,
                // 同一任务改回非重复时，历史遗留的独立截止值一并清空。
                dueEpochDay = null,
            )
        )
        // "这一次及以后"以这一天的实例为界；待办没有日期，用今天。
        val splitDay = occurrence.scheduledEpochDay ?: LocalDate.now().toEpochDay()
        applyRuleChange(taskId, splitDay, draft.repeat, draft.planEndEpochDay)
        if (draft.repeat == null && occurrence.ruleId != null) {
            taskDao.detachOccurrenceFromRule(occurrenceId)
        }
        taskDao.setSchedule(occurrenceId, scheduled?.toEpochDay())
    }

    private suspend fun applyRuleChange(
        taskId: String,
        splitDay: Long,
        repeat: RepeatSpec?,
        planEndEpochDay: Long?,
    ) {
        val current = taskDao.currentRule(taskId)
        when {
            repeat == null && current != null -> {
                // 结束重复：旧规则停在前一天，已生成的历史实例保留。
                taskDao.updateRule(
                    current.copy(
                        effectiveToEpochDay = splitDay - 1,
                        lastExpandedEpochDay = closingWatermark(current.lastExpandedEpochDay, splitDay - 1),
                    )
                )
            }

            repeat != null && current == null -> {
                // 重新开启重复：先清掉这一天起未完成的旧实例（含墓碑），否则唯一键会挡住新生成。
                taskDao.purgeUncompletedFrom(taskId, splitDay)
                insertRule(taskId, repeat, planEndEpochDay, splitDay, anchor = splitDay)
            }

            repeat != null && current != null -> {
                if (samePattern(current, repeat) && current.planEndEpochDay == planEndEpochDay) {
                    // 只改内容/截止日：不必重建实例，避免把未来任务删了又重新生成。
                    taskDao.updateRule(current.copy(planEndEpochDay = planEndEpochDay))
                } else {
                    taskDao.updateRule(
                        current.copy(
                            effectiveToEpochDay = splitDay - 1,
                            lastExpandedEpochDay = closingWatermark(current.lastExpandedEpochDay, splitDay - 1),
                        )
                    )
                    // 旧规则在这一天之后生成的实例与新规则无关：全部清掉（含已墓碑的），由新规则重新生成。
                    taskDao.purgeUncompletedFrom(taskId, splitDay)
                    insertRule(
                        taskId = taskId,
                        repeat = repeat,
                        planEnd = planEndEpochDay,
                        fromDay = splitDay,
                        // 保留原锚点，让"每隔几天"的节奏不因改规则而错位。
                        anchor = current.anchorEpochDay,
                    )
                }
            }
        }
    }

    private suspend fun insertRule(
        taskId: String,
        repeat: RepeatSpec,
        planEnd: Long?,
        fromDay: Long,
        anchor: Long,
    ) {
        taskDao.insertRule(
            RecurrenceRuleEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                type = repeat.type,
                intervalDays = repeat.intervalDays,
                weekdaysMask = repeat.weekdaysMask,
                monthDaysCsv = repeat.monthDaysCsv,
                anchorEpochDay = anchor,
                planEndEpochDay = planEnd,
                effectiveFromEpochDay = fromDay,
                lastExpandedEpochDay = fromDay - 1,
            )
        )
    }

    private fun samePattern(rule: RecurrenceRuleEntity, spec: RepeatSpec): Boolean =
        rule.type == spec.type &&
            rule.intervalDays == spec.intervalDays &&
            rule.weekdaysMask == spec.weekdaysMask &&
            rule.monthDaysCsv == spec.monthDaysCsv

    private fun closingWatermark(current: Long?, limit: Long): Long =
        if (current == null) limit else minOf(current, limit)

    /** 删除任务：整条任务墓碑保留历史（AC-28）；同时结束规则，避免继续为已删任务生成实例。 */
    suspend fun deleteTask(taskId: String) {
        reminderDao.deleteForTask(taskId)
        taskDao.currentRule(taskId)?.let { rule ->
            taskDao.updateRule(rule.copy(effectiveToEpochDay = LocalDate.now().toEpochDay() - 1))
        }
        taskDao.tombstoneTask(taskId, System.currentTimeMillis())
    }

    /**
     * 删除某一天的实例。
     * - THIS_ONLY：只跳过这一天，重新展开不会复活（行仍在，唯一键占位）；
     * - THIS_AND_FUTURE：停掉规则并墓碑未来的未完成实例，已完成的历史保留。
     */
    suspend fun deleteOccurrence(taskId: String, occurrenceId: String, scope: EditScope) {
        val occurrence = taskDao.occurrenceById(occurrenceId)
        reminderDao.deleteForOccurrence(occurrenceId)
        if (scope == EditScope.THIS_ONLY || occurrence?.ruleId == null) {
            taskDao.skipOccurrence(occurrenceId, System.currentTimeMillis())
            return
        }
        // 规则与生成实例按原定日期展开。改期后的实例仍是本次删除的起点。
        val day = occurrence.originEpochDay
        taskDao.skipFrom(taskId, day, System.currentTimeMillis())
        taskDao.currentRule(taskId)?.let { rule ->
            taskDao.updateRule(
                rule.copy(
                    effectiveToEpochDay = day - 1,
                    lastExpandedEpochDay = closingWatermark(rule.lastExpandedEpochDay, day - 1),
                )
            )
        }
    }

    suspend fun scheduleTodo(occurrenceId: String, date: LocalDate?) {
        taskDao.setSchedule(occurrenceId, date?.toEpochDay())
        // 从待办箱安排到某天时排到该天末尾，避免插到用户已有顺序中间。
        if (date != null) {
            taskDao.updateSortOrder(occurrenceId, taskDao.maxSortOrder(date.toEpochDay()) + 1)
        }
    }

    suspend fun reorder(orderedOccurrenceIds: List<String>) {
        orderedOccurrenceIds.forEachIndexed { index, id -> taskDao.updateSortOrder(id, index) }
    }

    fun observeCurrentVersion(taskId: String): Flow<TaskVersionEntity?> = taskDao.observeCurrentVersion(taskId)

    /**
     * 勾选完成。归属日固定为原安排日，不取当前日期；补勾也走同一入口。
     */
    suspend fun complete(card: TaskCard, completedAtMillis: Long = System.currentTimeMillis()) {
        completionDao.insert(
            CompletionRecordEntity(
                id = UUID.randomUUID().toString(),
                occurrenceId = card.occurrenceId,
                taskId = card.taskId,
                attributionEpochDay = card.originEpochDay,
                completedAtEpochMillis = completedAtMillis,
                recordedAtEpochMillis = System.currentTimeMillis(),
            )
        )
    }

    /** 撤销勾选：保留记录行，只标记撤销时间。 */
    suspend fun uncomplete(occurrenceId: String, atMillis: Long = System.currentTimeMillis()) {
        completionDao.revoke(occurrenceId, atMillis)
    }

    suspend fun completedDays(taskId: String): Int = completionDao.distinctCompletedDays(taskId)

    /** 编辑器需要的额外信息：重复规则、计划截止、提醒时间、是否重复任务。 */
    suspend fun editorExtras(taskId: String): EditorExtras {
        val rule = taskDao.currentRule(taskId)
        val version = taskDao.currentVersion(taskId)
        return EditorExtras(
            repeat = rule?.let {
                RepeatSpec(
                    type = it.type,
                    intervalDays = it.intervalDays,
                    weekdaysMask = it.weekdaysMask,
                    monthDaysCsv = it.monthDaysCsv,
                )
            },
            planEndEpochDay = rule?.planEndEpochDay,
            reminderMinuteOfDay = version?.reminderMinuteOfDay,
            isRecurring = rule != null,
            dueEpochDay = version?.dueEpochDay,
        )
    }

    // 标签
    suspend fun createTag(name: String): String {
        val id = UUID.randomUUID().toString()
        tagDao.upsert(
            TagEntity(
                id = id,
                name = name,
                sortOrder = 0,
                createdAtEpochMillis = System.currentTimeMillis(),
            )
        )
        return id
    }

    suspend fun renameTag(tagId: String, name: String) = tagDao.rename(tagId, name)

    /**
     * 删除标签：使用该标签的任务变为"无标签"，历史记录与统计不删除（2026-11-02 确认）。
     */
    suspend fun deleteTag(tagId: String) {
        taskDao.clearTagFromCurrentVersions(tagId)
        tagDao.archive(tagId)
    }
}

private fun DayTaskRow.toCard() = TaskCard(
    occurrenceId = occurrenceId,
    taskId = taskId,
    title = title,
    description = description,
    colorArgb = colorArgb,
    tagId = tagId,
    tagName = tagName,
    timerMode = timerMode,
    timerTargetMinutes = timerTargetMinutes,
    completed = completedAtEpochMillis != null,
    repeatType = repeatType,
    sortOrder = sortOrder,
    scheduledEpochDay = scheduledEpochDay,
    originEpochDay = originEpochDay,
    completedAtEpochMillis = completedAtEpochMillis,
    dueEpochDay = dueEpochDay,
    reminderMinuteOfDay = reminderMinuteOfDay,
)

/** 判断某条规则是否属于"跳过节假日"类，供界面文案使用。 */
fun RepeatSpec.skipsHolidays(): Boolean = type == RecurrenceTypes.DAILY_SKIP_HOLIDAYS
