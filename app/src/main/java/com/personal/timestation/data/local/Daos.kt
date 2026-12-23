package com.personal.timestation.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// 公开列表与启动计时使用同一判定。已关闭的重复规则可保留历史实例。
private const val ELIGIBLE_FOCUS_TASKS = """
    FROM task_versions v
    JOIN tasks t ON t.id = v.taskId
    WHERE v.effectiveToEpochDay IS NULL AND t.deletedAtEpochMillis IS NULL
      AND (
          EXISTS (
              SELECT 1 FROM recurrence_rules r
              WHERE r.taskId = t.id AND r.effectiveToEpochDay IS NULL
                AND (r.planEndEpochDay IS NULL OR r.planEndEpochDay >= :todayEpochDay)
          )
          OR EXISTS (
              SELECT 1 FROM task_occurrences o
              LEFT JOIN recurrence_rules r ON r.id = o.ruleId
              WHERE o.taskId = t.id AND o.skipped = 0 AND o.deletedAtEpochMillis IS NULL
                AND (
                    r.effectiveToEpochDay IS NULL
                    OR (o.originEpochDay <= r.effectiveToEpochDay
                        AND COALESCE(o.scheduledEpochDay, o.originEpochDay) >= :todayEpochDay)
                    OR (o.originEpochDay > r.effectiveToEpochDay AND NOT EXISTS (
                        SELECT 1 FROM completion_records c
                        WHERE c.occurrenceId = o.id AND c.revokedAtEpochMillis IS NULL
                    ))
                )
          )
      )
"""

/**
 * 首页/月历一行任务所需的扁平结果。
 * 版本取"当前生效版本"（effectiveToEpochDay 为空），因此改名后历史日期也显示现在的名称，
 * 与 2026-11-02 确认的口径一致。
 */
data class ReminderTargetRow(
    val occurrenceId: String,
    val taskId: String,
    val scheduledEpochDay: Long,
    val reminderMinuteOfDay: Int,
)

/** 专注页可关联的任务（只取当前生效版本，不含已删除任务）。 */
data class FocusTaskRow(
    val taskId: String,
    val title: String,
    val colorArgb: Int?,
    val tagId: String?,
    val timerMode: String,
    val timerTargetMinutes: Int?,
)

data class DayTaskRow(
    val occurrenceId: String,
    val taskId: String,
    val originEpochDay: Long,
    val scheduledEpochDay: Long?,
    val sortOrder: Int,
    val title: String,
    val description: String?,
    val colorArgb: Int?,
    val tagId: String?,
    val tagName: String?,
    val timerMode: String,
    val timerTargetMinutes: Int?,
    val completedAtEpochMillis: Long?,
    val repeatType: String?,
    /** 每天提醒时刻（0..1439）；null 表示不提醒。 */
    val reminderMinuteOfDay: Int? = null,
    /**
     * 展示用截止日：只对重复任务有效，取"整个重复计划的结束日"（recurrence_rules.planEndEpochDay）。
     * 非重复任务恒为 null，不使用遗留的 task_versions.dueEpochDay。
     */
    val dueEpochDay: Long? = null,
)

@Dao
interface TaskDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVersion(version: TaskVersionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRule(rule: RecurrenceRuleEntity)

    /**
     * 实例写入必须显式区分：
     * - insertOccurrence 遇到 (taskId, originEpochDay) 冲突直接失败，避免悄悄改写已存在的实例；
     * - insertOccurrenceIfAbsent 供重复计划补齐使用，已存在则忽略，保证多次展开结果一致。
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOccurrence(occurrence: TaskOccurrenceEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOccurrenceIfAbsent(occurrence: TaskOccurrenceEntity): Long

    @Query("SELECT * FROM task_versions WHERE taskId = :taskId AND effectiveToEpochDay IS NULL LIMIT 1")
    suspend fun currentVersion(taskId: String): TaskVersionEntity?

    /** 事件统计：每个任务只取当前版本；历史已删除任务也保留身份与快照。 */
    @Query("SELECT * FROM task_versions WHERE effectiveToEpochDay IS NULL")
    suspend fun allCurrentVersions(): List<TaskVersionEntity>

    @Query("SELECT id FROM tasks WHERE deletedAtEpochMillis IS NOT NULL")
    suspend fun deletedTaskIds(): List<String>

    @Query("SELECT MIN(createdAtEpochMillis) FROM tasks")
    suspend fun firstCreatedAt(): Long?

    /** 专注页关联面板：所有未删除任务，按标题排序；已配置计时的任务排前面。 */
    @Query(
        """
        SELECT v.taskId AS taskId, v.title AS title, v.colorArgb AS colorArgb, v.tagId AS tagId,
               v.timerMode AS timerMode, v.timerTargetMinutes AS timerTargetMinutes
        """ + ELIGIBLE_FOCUS_TASKS + """
        ORDER BY CASE WHEN v.timerMode = 'NONE' THEN 1 ELSE 0 END ASC, v.title ASC
        """
    )
    fun observeFocusTaskOptions(todayEpochDay: Long): Flow<List<FocusTaskRow>>

    @Query("SELECT * FROM task_versions WHERE id = :versionId")
    suspend fun versionById(versionId: String): TaskVersionEntity?

    @Update
    suspend fun updateVersion(version: TaskVersionEntity)

    @Query("SELECT * FROM task_versions WHERE tagId = :tagId AND effectiveToEpochDay IS NULL")
    suspend fun versionsUsingTag(tagId: String): List<TaskVersionEntity>

    @Query("UPDATE task_versions SET tagId = NULL WHERE tagId = :tagId AND effectiveToEpochDay IS NULL")
    suspend fun clearTagFromCurrentVersions(tagId: String)

    @Query("SELECT * FROM recurrence_rules WHERE taskId = :taskId AND effectiveToEpochDay IS NULL LIMIT 1")
    suspend fun currentRule(taskId: String): RecurrenceRuleEntity?

    @Update
    suspend fun updateRule(rule: RecurrenceRuleEntity)

    @Query(
        """
        SELECT * FROM task_versions
        WHERE taskId = :taskId AND effectiveToEpochDay IS NULL
        LIMIT 1
        """
    )
    fun observeCurrentVersion(taskId: String): Flow<TaskVersionEntity?>

    @Query("SELECT * FROM task_occurrences WHERE taskId = :taskId AND originEpochDay = :originEpochDay LIMIT 1")
    suspend fun occurrence(taskId: String, originEpochDay: Long): TaskOccurrenceEntity?

    @Query(
        """
        SELECT o.id AS occurrenceId, o.taskId AS taskId, o.originEpochDay AS originEpochDay,
               o.scheduledEpochDay AS scheduledEpochDay, o.sortOrder AS sortOrder,
               COALESCE(ov.title, v.title) AS title,
               COALESCE(ov.description, v.description) AS description,
               COALESCE(ov.colorArgb, v.colorArgb) AS colorArgb,
               COALESCE(ov.tagId, v.tagId) AS tagId, g.name AS tagName,
               COALESCE(ov.timerMode, v.timerMode) AS timerMode,
               COALESCE(ov.timerTargetMinutes, v.timerTargetMinutes) AS timerTargetMinutes,
               (SELECT c.completedAtEpochMillis FROM completion_records c
                  WHERE c.occurrenceId = o.id AND c.revokedAtEpochMillis IS NULL
                  ORDER BY c.recordedAtEpochMillis DESC LIMIT 1) AS completedAtEpochMillis,
               (SELECT r.type FROM recurrence_rules r
                  WHERE r.taskId = o.taskId AND r.effectiveToEpochDay IS NULL LIMIT 1) AS repeatType,
               v.reminderMinuteOfDay AS reminderMinuteOfDay,
               (SELECT r.planEndEpochDay FROM recurrence_rules r
                  WHERE r.taskId = o.taskId AND r.effectiveToEpochDay IS NULL LIMIT 1) AS dueEpochDay
        FROM task_occurrences o
        JOIN tasks t ON t.id = o.taskId AND t.deletedAtEpochMillis IS NULL
        JOIN task_versions v ON v.taskId = o.taskId AND v.effectiveToEpochDay IS NULL
        LEFT JOIN occurrence_overrides ov ON ov.occurrenceId = o.id
        LEFT JOIN tags g ON g.id = COALESCE(ov.tagId, v.tagId)
        WHERE o.scheduledEpochDay = :epochDay
          AND o.skipped = 0
          AND o.deletedAtEpochMillis IS NULL
        ORDER BY (completedAtEpochMillis IS NOT NULL) ASC, o.sortOrder ASC, o.createdAtEpochMillis ASC
        """
    )
    fun observeDay(epochDay: Long): Flow<List<DayTaskRow>>

    @Query(
        """
        SELECT o.id AS occurrenceId, o.taskId AS taskId, o.originEpochDay AS originEpochDay,
               o.scheduledEpochDay AS scheduledEpochDay, o.sortOrder AS sortOrder,
               COALESCE(ov.title, v.title) AS title,
               COALESCE(ov.description, v.description) AS description,
               COALESCE(ov.colorArgb, v.colorArgb) AS colorArgb,
               COALESCE(ov.tagId, v.tagId) AS tagId, g.name AS tagName,
               COALESCE(ov.timerMode, v.timerMode) AS timerMode,
               COALESCE(ov.timerTargetMinutes, v.timerTargetMinutes) AS timerTargetMinutes,
               (SELECT c.completedAtEpochMillis FROM completion_records c
                  WHERE c.occurrenceId = o.id AND c.revokedAtEpochMillis IS NULL
                  ORDER BY c.recordedAtEpochMillis DESC LIMIT 1) AS completedAtEpochMillis,
               (SELECT r.type FROM recurrence_rules r
                  WHERE r.taskId = o.taskId AND r.effectiveToEpochDay IS NULL LIMIT 1) AS repeatType,
               v.reminderMinuteOfDay AS reminderMinuteOfDay,
               (SELECT r.planEndEpochDay FROM recurrence_rules r
                  WHERE r.taskId = o.taskId AND r.effectiveToEpochDay IS NULL LIMIT 1) AS dueEpochDay
        FROM task_occurrences o
        JOIN tasks t ON t.id = o.taskId AND t.deletedAtEpochMillis IS NULL
        JOIN task_versions v ON v.taskId = o.taskId AND v.effectiveToEpochDay IS NULL
        LEFT JOIN occurrence_overrides ov ON ov.occurrenceId = o.id
        LEFT JOIN tags g ON g.id = COALESCE(ov.tagId, v.tagId)
        WHERE o.scheduledEpochDay BETWEEN :fromEpochDay AND :toEpochDay
          AND o.skipped = 0
          AND o.deletedAtEpochMillis IS NULL
        ORDER BY o.scheduledEpochDay ASC, o.sortOrder ASC
        """
    )
    fun observeRange(fromEpochDay: Long, toEpochDay: Long): Flow<List<DayTaskRow>>

    @Query("UPDATE task_occurrences SET sortOrder = :sortOrder WHERE id = :occurrenceId")
    suspend fun updateSortOrder(occurrenceId: String, sortOrder: Int)

    @Query(
        "SELECT COALESCE(MAX(sortOrder), -1) FROM task_occurrences " +
            "WHERE scheduledEpochDay = :epochDay AND deletedAtEpochMillis IS NULL"
    )
    suspend fun maxSortOrder(epochDay: Long): Int

    /** 待办：尚未安排日期的任务，只出现在待办箱。 */
    @Query(
        """
        SELECT o.id AS occurrenceId, o.taskId AS taskId, o.originEpochDay AS originEpochDay,
               o.scheduledEpochDay AS scheduledEpochDay, o.sortOrder AS sortOrder,
               COALESCE(ov.title, v.title) AS title,
               COALESCE(ov.description, v.description) AS description,
               COALESCE(ov.colorArgb, v.colorArgb) AS colorArgb,
               COALESCE(ov.tagId, v.tagId) AS tagId, g.name AS tagName,
               COALESCE(ov.timerMode, v.timerMode) AS timerMode,
               COALESCE(ov.timerTargetMinutes, v.timerTargetMinutes) AS timerTargetMinutes,
               (SELECT c.completedAtEpochMillis FROM completion_records c
                  WHERE c.occurrenceId = o.id AND c.revokedAtEpochMillis IS NULL
                  ORDER BY c.recordedAtEpochMillis DESC LIMIT 1) AS completedAtEpochMillis,
               (SELECT r.type FROM recurrence_rules r
                  WHERE r.taskId = o.taskId AND r.effectiveToEpochDay IS NULL LIMIT 1) AS repeatType,
               v.reminderMinuteOfDay AS reminderMinuteOfDay,
               (SELECT r.planEndEpochDay FROM recurrence_rules r
                  WHERE r.taskId = o.taskId AND r.effectiveToEpochDay IS NULL LIMIT 1) AS dueEpochDay
        FROM task_occurrences o
        JOIN tasks t ON t.id = o.taskId AND t.deletedAtEpochMillis IS NULL
        JOIN task_versions v ON v.taskId = o.taskId AND v.effectiveToEpochDay IS NULL
        LEFT JOIN occurrence_overrides ov ON ov.occurrenceId = o.id
        LEFT JOIN tags g ON g.id = COALESCE(ov.tagId, v.tagId)
        WHERE o.scheduledEpochDay IS NULL
          AND o.skipped = 0
          AND o.deletedAtEpochMillis IS NULL
        ORDER BY o.createdAtEpochMillis ASC
        """
    )
    fun observeTodos(): Flow<List<DayTaskRow>>

    @Query("UPDATE task_occurrences SET scheduledEpochDay = :epochDay WHERE id = :occurrenceId")
    suspend fun setSchedule(occurrenceId: String, epochDay: Long?)

    @Query("UPDATE task_occurrences SET scheduledEpochDay = :epochDay WHERE id = :occurrenceId")
    suspend fun rescheduleOccurrence(occurrenceId: String, epochDay: Long)

    @Query("UPDATE task_occurrences SET skipped = 1, deletedAtEpochMillis = :atEpochMillis WHERE id = :occurrenceId")
    suspend fun skipOccurrence(occurrenceId: String, atEpochMillis: Long)

    @Query("UPDATE tasks SET deletedAtEpochMillis = :atEpochMillis WHERE id = :taskId")
    suspend fun tombstoneTask(taskId: String, atEpochMillis: Long)

    @Query("SELECT EXISTS(SELECT 1 " + ELIGIBLE_FOCUS_TASKS + " AND t.id = :taskId)")
    suspend fun canLinkFocusTask(taskId: String, todayEpochDay: Long): Boolean

    @Query("UPDATE task_occurrences SET ruleId = NULL WHERE id = :occurrenceId")
    suspend fun detachOccurrenceFromRule(occurrenceId: String)

    // ---- 重复展开 ----

    /** 只展开仍然存活的任务；已墓碑的任务不再生成新实例。 */
    @Query(
        """
        SELECT r.* FROM recurrence_rules r
        JOIN tasks t ON t.id = r.taskId AND t.deletedAtEpochMillis IS NULL
        WHERE r.effectiveToEpochDay IS NULL
        """
    )
    suspend fun activeRules(): List<RecurrenceRuleEntity>

    @Query("SELECT * FROM recurrence_rules WHERE id = :ruleId")
    suspend fun ruleById(ruleId: String): RecurrenceRuleEntity?

    /** 展开水位只前进不后退，除非显式重建（传 null）。 */
    @Query("UPDATE recurrence_rules SET lastExpandedEpochDay = :epochDay WHERE id = :ruleId")
    suspend fun markExpanded(ruleId: String, epochDay: Long?)

    @Query("SELECT * FROM task_occurrences WHERE id = :id")
    suspend fun occurrenceById(id: String): TaskOccurrenceEntity?

    @Query(
        "SELECT * FROM task_occurrences WHERE taskId = :taskId " +
            "AND originEpochDay BETWEEN :fromEpochDay AND :toEpochDay ORDER BY originEpochDay ASC"
    )
    suspend fun occurrencesBetween(taskId: String, fromEpochDay: Long, toEpochDay: Long): List<TaskOccurrenceEntity>

    /**
     * "删除本次及以后"：只墓碑未完成的实例，已完成的保留为历史（AC-09）。
     * 不物理删除，否则重新展开规则会把它们复活。
     */
    @Query(
        """
        UPDATE task_occurrences SET skipped = 1, deletedAtEpochMillis = :atEpochMillis
        WHERE taskId = :taskId AND originEpochDay >= :fromEpochDay AND deletedAtEpochMillis IS NULL
          AND id NOT IN (SELECT occurrenceId FROM completion_records WHERE revokedAtEpochMillis IS NULL)
        """
    )
    suspend fun skipFrom(taskId: String, fromEpochDay: Long, atEpochMillis: Long)

    /**
     * 重新定义计划时使用：把这一天起未完成的实例（含已墓碑的）彻底删掉，
     * 让新规则能重新生成。否则"删除本次及以后"之后再开启重复会一直被旧墓碑挡住。
     * 已完成的实例始终保留。
     */
    @Query(
        """
        DELETE FROM task_occurrences
        WHERE taskId = :taskId AND originEpochDay >= :fromEpochDay
          AND id NOT IN (SELECT occurrenceId FROM completion_records WHERE revokedAtEpochMillis IS NULL)
        """
    )
    suspend fun purgeUncompletedFrom(taskId: String, fromEpochDay: Long)

    // ---- 单次覆盖 ----

    @Upsert
    suspend fun upsertOverride(override: OccurrenceOverrideEntity)

    @Query("SELECT * FROM occurrence_overrides WHERE occurrenceId = :occurrenceId")
    suspend fun overrideFor(occurrenceId: String): OccurrenceOverrideEntity?

    @Query("DELETE FROM occurrence_overrides WHERE occurrenceId = :occurrenceId")
    suspend fun deleteOverride(occurrenceId: String)
}

@Dao
interface CompletionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: CompletionRecordEntity)

    @Query(
        """
        SELECT * FROM completion_records
        WHERE occurrenceId = :occurrenceId AND revokedAtEpochMillis IS NULL
        ORDER BY recordedAtEpochMillis DESC LIMIT 1
        """
    )
    suspend fun activeFor(occurrenceId: String): CompletionRecordEntity?

    @Query(
        """
        UPDATE completion_records SET revokedAtEpochMillis = :atEpochMillis
        WHERE occurrenceId = :occurrenceId AND revokedAtEpochMillis IS NULL
        """
    )
    suspend fun revoke(occurrenceId: String, atEpochMillis: Long)

    /** 累计天数口径：同一任务同一天只计一次。 */
    @Query(
        """
        SELECT COUNT(DISTINCT attributionEpochDay) FROM completion_records
        WHERE taskId = :taskId AND revokedAtEpochMillis IS NULL
        """
    )
    suspend fun distinctCompletedDays(taskId: String): Int

    /** 事件统计一次取完全部完成天数，避免逐任务查询。 */
    @Query("SELECT taskId, COUNT(DISTINCT attributionEpochDay) AS days FROM completion_records WHERE revokedAtEpochMillis IS NULL AND attributionEpochDay BETWEEN :from AND :to GROUP BY taskId")
    suspend fun completedDaysByTask(from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE): List<TaskDayCount>

    @Query("SELECT DISTINCT attributionEpochDay FROM completion_records WHERE taskId = :taskId AND revokedAtEpochMillis IS NULL")
    suspend fun completedDays(taskId: String): List<Long>
}

data class TaskDayCount(val taskId: String, val days: Int)

@Dao
interface TagDao {

    @Query("SELECT * FROM tags WHERE archived = 0 ORDER BY sortOrder ASC, name ASC")
    fun observeActive(): Flow<List<TagEntity>>

    /** 包含已归档标签：历史分组仍显示当前名称，不归错到别的标签。 */
    @Query("SELECT * FROM tags")
    suspend fun all(): List<TagEntity>

    @Upsert
    suspend fun upsert(tag: TagEntity)

    @Query("UPDATE tags SET name = :name WHERE id = :tagId")
    suspend fun rename(tagId: String, name: String)

    @Query("UPDATE tags SET archived = 1 WHERE id = :tagId")
    suspend fun archive(tagId: String)

    @Query("SELECT COUNT(*) FROM task_versions WHERE tagId = :tagId AND effectiveToEpochDay IS NULL")
    suspend fun taskCountUsing(tagId: String): Int
}

@Dao
interface FocusDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: FocusSessionEntity)

    @Update
    suspend fun updateSession(session: FocusSessionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSegments(segments: List<FocusSegmentEntity>)

    @Query("SELECT * FROM focus_sessions WHERE id = :id")
    suspend fun session(id: String): FocusSessionEntity?

    /** 未结算的会话。正常运行时最多一条；多于一条说明历史上有异常，需逐个结算。 */
    @Query("SELECT * FROM focus_sessions WHERE state IN ('RUNNING','PAUSED') ORDER BY startedAtEpochMillis ASC")
    suspend fun unsettledSessions(): List<FocusSessionEntity>

    /**
     * 统计取数：次数按归属日命中，时长按片段与范围的交集命中。
     * 两条都要，缺一条就会漏掉「昨天 23:40 开始、今天 00:20 结束」这类跨午夜记录。
     */
    @Query(
        """
        SELECT s.* FROM focus_sessions s
        WHERE s.state = 'FINISHED' AND (
            s.attributionEpochDay BETWEEN :fromEpochDay AND :toEpochDay
            OR EXISTS (
                SELECT 1 FROM focus_segments g
                WHERE g.sessionId = s.id
                  AND g.endEpochMillis > :fromMillis
                  AND g.startEpochMillis < :toMillis
            )
        )
        """
    )
    suspend fun finishedInRange(
        fromEpochDay: Long,
        toEpochDay: Long,
        fromMillis: Long,
        toMillis: Long,
    ): List<FocusSessionEntity>

    @Query("SELECT * FROM focus_sessions WHERE state = 'FINISHED' AND taskId = :taskId")
    suspend fun finishedForTask(taskId: String): List<FocusSessionEntity>

    @Query("SELECT MIN(startedAtEpochMillis) FROM focus_sessions WHERE state = 'FINISHED' AND valid = 1")
    suspend fun firstValidStartedAt(): Long?

    @Query("SELECT * FROM focus_segments WHERE sessionId = :sessionId ORDER BY startEpochMillis ASC")
    suspend fun segmentsOf(sessionId: String): List<FocusSegmentEntity>

    @Query("SELECT * FROM focus_segments WHERE sessionId IN (:sessionIds) ORDER BY startEpochMillis ASC")
    suspend fun segmentsOf(sessionIds: List<String>): List<FocusSegmentEntity>

    /**
     * 周视图的刷新信号：任何会话写入/删除都会让这个 Flow 重新发射，
     * 页面据此重算时间轴，不必依赖用户手动刷新。
     */
    @Query("SELECT COUNT(*) FROM focus_sessions")
    fun observeSessionCount(): Flow<Int>

    /** 删除任务后仍按 taskId 统计历史（AC-28）。 */
    @Query(
        """
        SELECT COALESCE(SUM(effectiveMillis), 0) FROM focus_sessions
        WHERE state = 'FINISHED' AND valid = 1 AND taskId = :taskId
        """
    )
    suspend fun totalMillisForTask(taskId: String): Long
}

@Dao
interface TimerCheckpointDao {

    @Upsert
    suspend fun save(checkpoint: TimerCheckpointEntity)

    @Query("SELECT * FROM timer_checkpoint WHERE id = 1")
    suspend fun load(): TimerCheckpointEntity?

    /** 心跳：把已跑时长固化到检查点，并把新的起点对齐到此刻（D06）。 */
    @Query(
        """
        UPDATE timer_checkpoint
        SET accumulatedMillis = :accumulatedMillis,
            lastResumedElapsedRealtime = :elapsedRealtime,
            lastResumedEpochMillis = :epochMillis,
            lastHeartbeatElapsedRealtime = :elapsedRealtime,
            lastHeartbeatEpochMillis = :epochMillis,
            updatedAtEpochMillis = :epochMillis
        WHERE id = 1
        """
    )
    suspend fun beat(accumulatedMillis: Long, elapsedRealtime: Long, epochMillis: Long): Int

    @Query(
        """
        UPDATE timer_checkpoint
        SET restStartedAtEpochMillis = :startedAt, restUntilEpochMillis = :until,
            restPlannedMillis = :planned, updatedAtEpochMillis = :now
        WHERE id = 1
        """
    )
    suspend fun updateRest(
        startedAt: Long?,
        until: Long?,
        planned: Long,
        now: Long,
    ): Int

    @Query("DELETE FROM timer_checkpoint")
    suspend fun clear()
}

@Dao
interface ReminderDao {

    @Upsert
    suspend fun upsert(reminder: ReminderEntity)

    @Query("SELECT * FROM reminders WHERE triggerAtEpochMillis >= :fromMillis AND scheduled = 1")
    suspend fun upcoming(fromMillis: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE occurrenceId = :occurrenceId")
    suspend fun forOccurrence(occurrenceId: String): List<ReminderEntity>

    @Query("DELETE FROM reminders WHERE occurrenceId = :occurrenceId")
    suspend fun deleteForOccurrence(occurrenceId: String)

    @Query("DELETE FROM reminders WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: String)

    @Query("SELECT * FROM reminders WHERE scheduled = 1 AND triggerAtEpochMillis <= :nowMillis")
    suspend fun overdue(nowMillis: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE scheduled = 1 AND triggerAtEpochMillis BETWEEN :fromMillis AND :toMillis")
    suspend fun between(fromMillis: Long, toMillis: Long): List<ReminderEntity>

    @Query("DELETE FROM reminders WHERE triggerAtEpochMillis < :beforeMillis")
    suspend fun deleteBefore(beforeMillis: Long)

    /** 恢复备份前枚举旧提醒 id，逐条取消系统闹钟。 */
    @Query("SELECT id FROM reminders")
    suspend fun allReminderIds(): List<String>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun byId(id: String): ReminderEntity?

    @Query(
        "SELECT * FROM reminders WHERE taskId = :taskId AND scheduled = 1 " +
            "AND triggerAtEpochMillis > :afterMillis ORDER BY triggerAtEpochMillis ASC LIMIT 1"
    )
    suspend fun nextForTask(taskId: String, afterMillis: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE triggerAtEpochMillis >= :fromMillis AND triggerAtEpochMillis < :toMillis")
    suspend fun inWindow(fromMillis: Long, toMillis: Long): List<ReminderEntity>

    @Query("DELETE FROM reminders WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    /**
     * 需要建提醒的实例：当前版本设了提醒时间、未完成、未删除。
     * 完成状态在这里过滤，避免给已完成的任务排提醒。
     */
    @Query(
        """
        SELECT o.id AS occurrenceId, o.taskId AS taskId,
               o.scheduledEpochDay AS scheduledEpochDay,
               v.reminderMinuteOfDay AS reminderMinuteOfDay
        FROM task_occurrences o
        JOIN tasks t ON t.id = o.taskId AND t.deletedAtEpochMillis IS NULL
        JOIN task_versions v ON v.taskId = o.taskId AND v.effectiveToEpochDay IS NULL
        WHERE o.scheduledEpochDay BETWEEN :fromEpochDay AND :toEpochDay
          AND o.skipped = 0 AND o.deletedAtEpochMillis IS NULL
          AND v.reminderMinuteOfDay IS NOT NULL
          AND NOT EXISTS (
              SELECT 1 FROM completion_records c
              WHERE c.occurrenceId = o.id AND c.revokedAtEpochMillis IS NULL
          )
        """
    )
    suspend fun reminderTargets(fromEpochDay: Long, toEpochDay: Long): List<ReminderTargetRow>
}

@Dao
interface HolidayDao {

    @Upsert
    suspend fun upsertAll(days: List<HolidayDayEntity>)

    @Query("SELECT * FROM holiday_days WHERE epochDay BETWEEN :fromEpochDay AND :toEpochDay")
    suspend fun between(fromEpochDay: Long, toEpochDay: Long): List<HolidayDayEntity>

    @Query("SELECT * FROM holiday_days WHERE epochDay = :epochDay")
    suspend fun at(epochDay: Long): HolidayDayEntity?

    @Query("SELECT COUNT(*) FROM holiday_days")
    suspend fun count(): Int

    @Query("SELECT MAX(dataVersion) FROM holiday_days")
    suspend fun latestVersion(): String?

    /** 已有数据的年份；空表示该年未公布或未同步。 */
    @Query("SELECT DISTINCT CAST(dataVersion AS INTEGER) FROM holiday_days")
    suspend fun distinctYears(): List<Int>
}

@Dao
interface SettingsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: AppSettingEntity)

    @Query("SELECT value FROM app_settings WHERE key = :key")
    fun observe(key: String): Flow<String?>

    @Query("SELECT value FROM app_settings WHERE key = :key")
    suspend fun get(key: String): String?
}

/** 早起与睡觉打卡。 */
@Dao
interface CheckInDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(checkIn: CheckInEntity): Long

    @Query("SELECT * FROM check_ins WHERE epochDay BETWEEN :fromEpochDay AND :toEpochDay ORDER BY atEpochMillis ASC")
    fun observeBetween(fromEpochDay: Long, toEpochDay: Long): Flow<List<CheckInEntity>>

    @Query("SELECT * FROM check_ins WHERE epochDay = :epochDay ORDER BY atEpochMillis ASC")
    suspend fun forDay(epochDay: Long): List<CheckInEntity>

    @Query("SELECT * FROM check_ins")
    suspend fun all(): List<CheckInEntity>
}

/**
 * 清单排序位置读写（第三次改进 P2）。位置只在用户拖动排序后写入，
 * 未写入的条目按原有顺序回退，保证升级后首次打开的顺序不变。
 */
@Dao
interface ListOrderDao {

    @Query("SELECT * FROM list_positions")
    fun observeAll(): Flow<List<ListPositionEntity>>

    @Query("SELECT * FROM list_positions")
    suspend fun all(): List<ListPositionEntity>

    @Upsert
    suspend fun upsertAll(rows: List<ListPositionEntity>)
}
