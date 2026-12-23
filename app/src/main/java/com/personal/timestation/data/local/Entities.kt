package com.personal.timestation.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 全部日期在库中以 epochDay（LocalDate.toEpochDay）保存，便于范围查询与索引；
 * 全部时刻以 epoch 毫秒保存。展示层负责格式化，不做二次取整。
 *
 * 历史不可丢的原则：
 * - 任务不物理删除，使用 deletedAtEpochMillis 墓碑（AC-28）。
 * - 完成记录、专注记录不设外键级联，任务墓碑后仍能按 taskId 查到（AC-28）。
 */

@Entity(tableName = "tags", indices = [Index("name")])
data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAtEpochMillis: Long,
)

@Entity(tableName = "tasks", indices = [Index("deletedAtEpochMillis"), Index("archived")])
data class TaskEntity(
    @PrimaryKey val id: String,
    val createdAtEpochMillis: Long,
    val archived: Boolean = false,
    /** 非空表示已删除；数据保留供历史统计使用。 */
    val deletedAtEpochMillis: Long? = null,
)

/**
 * 任务内容按时间版本保存：改名、改标签、改计时配置不覆盖历史。
 * 同一 taskId 的生效区间不重叠，由唯一索引 (taskId, effectiveFromEpochDay) 保证。
 */
@Entity(
    tableName = "task_versions",
    indices = [
        Index("taskId"),
        Index(value = ["taskId", "effectiveFromEpochDay"], unique = true),
        Index("tagId"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.NO_ACTION,
        ),
    ],
)
data class TaskVersionEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val title: String,
    val description: String? = null,
    /** null 表示自动分配颜色。 */
    val colorArgb: Int? = null,
    val tagId: String? = null,
    /** NONE / COUNTDOWN / STOPWATCH */
    val timerMode: String = TimerMode.NONE,
    val timerTargetMinutes: Int? = null,
    /** 每天第几分钟提醒（0..1439）；null 表示不提醒。一个任务一个提醒时间（2026-11-02 确认）。 */
    val reminderMinuteOfDay: Int? = null,
    val effectiveFromEpochDay: Long,
    /** null 表示当前仍生效。 */
    val effectiveToEpochDay: Long? = null,
    /**
     * 任务自身截止日（2026-11-04 确认）：与"安排日期""重复计划截止日"分开。
     * null 表示没有截止日，清单不显示倒计时。
     */
    val dueEpochDay: Long? = null,
)

@Entity(
    tableName = "recurrence_rules",
    indices = [Index("taskId"), Index(value = ["taskId", "effectiveFromEpochDay"])],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.NO_ACTION,
        ),
    ],
)
data class RecurrenceRuleEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    /** DAILY / WEEKLY_DAYS / MONTHLY_DAYS / INTERVAL_DAYS / DAILY_SKIP_HOLIDAYS */
    val type: String,
    val intervalDays: Int? = null,
    /** bit0 = 周一 … bit6 = 周日 */
    val weekdaysMask: Int? = null,
    /** 逗号分隔的 1..31，空表示未使用 */
    val monthDaysCsv: String? = null,
    /** 重复锚点日，间隔计算与"本次及以后"拆分都以它为基准。 */
    val anchorEpochDay: Long,
    /** 整个重复计划的截止日；null 表示一直重复。 */
    val planEndEpochDay: Long? = null,
    val effectiveFromEpochDay: Long,
    val effectiveToEpochDay: Long? = null,
    /**
     * 已展开到哪一天（含）。只向前推进，保证补齐时不必从规则起点重算全部历史；
     * null 表示尚未展开过。
     */
    val lastExpandedEpochDay: Long? = null,
)

/**
 * 具体某一天要执行的任务实例。originEpochDay 是规则生成日，改期只改 scheduledEpochDay，
 * 唯一索引保证同一天不会为同一任务生成第二份实例。
 *
 * scheduledEpochDay 为 null 表示"待办"：暂未安排日期，只存在于待办箱，不进入任何一天的清单，
 * 也不会自动生成当天截止日期（PRD 5.4）。
 */
@Entity(
    tableName = "task_occurrences",
    indices = [
        Index(value = ["taskId", "originEpochDay"], unique = true),
        Index("scheduledEpochDay"),
        Index(value = ["scheduledEpochDay", "sortOrder"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.NO_ACTION,
        ),
    ],
)
data class TaskOccurrenceEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val ruleId: String? = null,
    val originEpochDay: Long,
    val scheduledEpochDay: Long? = null,
    val sortOrder: Int = 0,
    /** 被"仅这一次删除/跳过"，重新展开规则时不得复活。 */
    val skipped: Boolean = false,
    val deletedAtEpochMillis: Long? = null,
    val createdAtEpochMillis: Long,
)

/**
 * 单次覆盖：重复任务"只改这一次"的内容改动。
 *
 * 任务身份（taskId）不变，因此累计天数与时长连续；只有这一天显示覆盖后的内容。
 * 取消覆盖即删行，恢复到任务当前版本。
 */
@Entity(tableName = "occurrence_overrides", foreignKeys = [
    ForeignKey(
        entity = TaskOccurrenceEntity::class,
        parentColumns = ["id"],
        childColumns = ["occurrenceId"],
        onDelete = ForeignKey.CASCADE,
    ),
])
data class OccurrenceOverrideEntity(
    @PrimaryKey val occurrenceId: String,
    val title: String,
    val description: String? = null,
    val colorArgb: Int? = null,
    val tagId: String? = null,
    val timerMode: String = TimerMode.NONE,
    val timerTargetMinutes: Int? = null,
    val createdAtEpochMillis: Long,
)

/**
 * 完成记录。撤销不删除行，只写 revokedAtEpochMillis，保留完整轨迹。
 * attributionEpochDay 是归属日（原安排日），补勾也归到此字段，与操作日分开。
 */
@Entity(
    tableName = "completion_records",
    indices = [
        Index("occurrenceId"),
        Index(value = ["taskId", "attributionEpochDay"]),
    ],
)
data class CompletionRecordEntity(
    @PrimaryKey val id: String,
    val occurrenceId: String,
    val taskId: String,
    val attributionEpochDay: Long,
    /** 用户选择的原完成时刻（补勾时可改）；默认等于操作时刻。 */
    val completedAtEpochMillis: Long,
    /** 实际操作时刻，用于审计。 */
    val recordedAtEpochMillis: Long,
    val revokedAtEpochMillis: Long? = null,
)

@Entity(
    tableName = "focus_sessions",
    indices = [
        Index("taskId"),
        Index("occurrenceId"),
        Index("startedAtEpochMillis"),
    ],
)
data class FocusSessionEntity(
    @PrimaryKey val id: String,
    val taskId: String? = null,
    val occurrenceId: String? = null,
    /** COUNTDOWN / STOPWATCH */
    val mode: String,
    val plannedMillis: Long = 0L,
    /** RUNNING / PAUSED / FINISHED */
    val state: String,
    val startedAtEpochMillis: Long,
    val endedAtEpochMillis: Long? = null,
    /** 有效专注毫秒（已剔除暂停，且不超过目标）。 */
    val effectiveMillis: Long = 0L,
    val taskTitleSnapshot: String? = null,
    val createdAtEpochMillis: Long,
    /** 结束原因：TARGET_REACHED / MANUAL / ABNORMAL；运行中为空。 */
    val endReason: String? = null,
    /** 次数归属日，开始时写入（D08）：跨午夜的会话只给开始那天加一次。 */
    @ColumnInfo(defaultValue = "0") val attributionEpochDay: Long = 0L,
    /** 结算时固化的有效性：关联任务且有效时长满 60 秒（T39）。 */
    @ColumnInfo(defaultValue = "0") val valid: Boolean = false,
)

/**
 * 实际运行片段。暂停不产生片段；周视图与统计都从片段推导，避免两套口径。
 */
@Entity(
    tableName = "focus_segments",
    indices = [Index("sessionId"), Index("startEpochMillis")],
)
data class FocusSegmentEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
)

/** 当前计时状态（单行）。进程被杀后靠它判断是否存在未结算的计时，并按 D06 结算。 */
@Entity(tableName = "timer_checkpoint")
data class TimerCheckpointEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val sessionId: String,
    val taskId: String? = null,
    val mode: String,
    val plannedMillis: Long,
    val state: String,
    val startedAtEpochMillis: Long,
    val startedAtElapsedRealtime: Long,
    val accumulatedMillis: Long,
    val lastResumedElapsedRealtime: Long? = null,
    /** 本次运行片段开始的墙上时刻，用于暂停/结束时补齐片段。 */
    val lastResumedEpochMillis: Long? = null,
    val updatedAtEpochMillis: Long,
    /** 心跳：30 秒一次写入累计时长与墙上时刻，异常中断按它结算（D06）。 */
    @ColumnInfo(defaultValue = "0") val lastHeartbeatEpochMillis: Long = 0L,
    @ColumnInfo(defaultValue = "0") val lastHeartbeatElapsedRealtime: Long = 0L,
    /** 休息状态，休息不建会话、不计专注（T41）。 */
    val restStartedAtEpochMillis: Long? = null,
    val restUntilEpochMillis: Long? = null,
    @ColumnInfo(defaultValue = "300000") val restPlannedMillis: Long = 300_000L,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(
    tableName = "reminders",
    indices = [Index("occurrenceId"), Index("triggerAtEpochMillis")],
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val occurrenceId: String? = null,
    val triggerAtEpochMillis: Long,
    val scheduled: Boolean = true,
    val notificationId: Int,
)

/** 节假日与调休，月历展示与重复跳过读同一份数据。 */
@Entity(tableName = "holiday_days", indices = [Index("dataVersion")])
data class HolidayDayEntity(
    @PrimaryKey val epochDay: Long,
    val isWorkday: Boolean,
    val name: String? = null,
    val source: String,
    val dataVersion: String,
    val updatedAtEpochMillis: Long,
)

/** 键值设置（主题、格言等），与业务数据同库以便同事务备份恢复。 */
@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/**
 * 打卡记录：早起 / 睡觉。与专注记录完全分开，不计时长、不计次数、不计任务完成。
 * (type, epochDay) 唯一：一天每种类型只留首次，重复点击不新增也不覆盖时间。
 */
@Entity(
    tableName = "check_ins",
    indices = [
        Index("epochDay"),
        Index(value = ["type", "epochDay"], unique = true),
    ],
)
data class CheckInEntity(
    @PrimaryKey val id: String,
    /** EARLY / SLEEP */
    val type: String,
    /** 归属自然日：按实际发生时刻所属日期，不推算"前一晚"。 */
    val epochDay: Long,
    val atEpochMillis: Long,
    val createdAtEpochMillis: Long,
)

/** 按任务保存用户拖动后的顺序。 */
@Entity(tableName = "list_positions")
data class ListPositionEntity(
    @PrimaryKey val entryKey: String,
    val position: Int,
)

object CheckInType {
    const val EARLY = "EARLY"
    const val SLEEP = "SLEEP"
}

object TimerMode {
    const val NONE = "NONE"
    const val COUNTDOWN = "COUNTDOWN"
    const val STOPWATCH = "STOPWATCH"
}

object RecurrenceType {
    const val DAILY = "DAILY"
    const val WEEKLY_DAYS = "WEEKLY_DAYS"
    const val MONTHLY_DAYS = "MONTHLY_DAYS"
    const val INTERVAL_DAYS = "INTERVAL_DAYS"
    const val DAILY_SKIP_HOLIDAYS = "DAILY_SKIP_HOLIDAYS"
}

object SessionState {
    const val RUNNING = "RUNNING"
    const val PAUSED = "PAUSED"
    const val FINISHED = "FINISHED"
}
