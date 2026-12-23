package com.personal.timestation.data.recurrence

import androidx.room.withTransaction
import com.personal.timestation.core.recurrence.RecurrenceEngine
import com.personal.timestation.core.recurrence.RecurrenceRule
import com.personal.timestation.data.local.AppDatabase
import com.personal.timestation.data.local.RecurrenceRuleEntity
import com.personal.timestation.data.local.ReminderEntity
import com.personal.timestation.data.local.TaskOccurrenceEntity
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * 把重复规则展开成具体实例，并顺带维护提醒。
 *
 * 设计要点：
 * - 每条规则记住"已展开到哪天"，下次只补这一段，避免每次重扫全部历史；
 * - 写实例用 IGNORE，天然幂等，重复展开不会产生第二份；
 * - 长期没开 APP 时从水位补到未来，过去的缺口也会被补上，逾期与补勾才有对象（AC-10）；
 * - 只新增，不改动任何已有实例，历史不受影响（M3-02）。
 */
class RecurrenceMaterializer(
    private val database: AppDatabase,
    private val calendarProvider: suspend (fromEpochDay: Long, toEpochDay: Long) -> WorkdayCalendar,
    private val clock: () -> LocalDate = { LocalDate.now() },
) {
    private val taskDao = database.taskDao()
    private val reminderDao = database.reminderDao()

    /** 生成 + 提醒一起同步，返回新生成的实例数。 */
    suspend fun ensure(horizonDays: Int = HORIZON_DAYS): Int {
        val today = clock()
        val horizon = today.plusDays(horizonDays.toLong())
        val generated = expandRules(today, horizon)
        syncReminders(today, horizon)
        return generated
    }

    private suspend fun expandRules(today: LocalDate, horizon: LocalDate): Int {
        val rules = taskDao.activeRules()
        if (rules.isEmpty()) return 0

        // 一次性取回需要的节假日范围，避免每条规则各查一次。
        val earliest = rules.minOf { rule ->
            maxOf(rule.lastExpandedEpochDay?.plus(1) ?: rule.effectiveFromEpochDay, rule.effectiveFromEpochDay)
        }
        if (earliest > horizon.toEpochDay()) return 0
        val calendar = calendarProvider(earliest, horizon.toEpochDay())

        var created = 0
        rules.forEach { entity ->
            val start = maxOf(
                entity.lastExpandedEpochDay?.plus(1) ?: entity.effectiveFromEpochDay,
                entity.effectiveFromEpochDay,
                // 补齐上限：即使水位很早，也不一次铺出几千条实例。
                today.toEpochDay() - MAX_CATCH_UP_DAYS,
            )
            val end = minOf(
                horizon.toEpochDay(),
                entity.planEndEpochDay ?: Long.MAX_VALUE,
                entity.effectiveToEpochDay ?: Long.MAX_VALUE,
            )
            if (start > end) {
                // 仍要推进水位，否则每次启动都会重复进入这条分支。
                if (end >= entity.effectiveFromEpochDay && entity.lastExpandedEpochDay != end) {
                    taskDao.markExpanded(entity.id, end)
                }
                return@forEach
            }

            val days = RecurrenceEngine.expand(entity.toDomain(), start, end, calendar::isWorkday)
            days.forEach { epochDay ->
                val inserted = taskDao.insertOccurrenceIfAbsent(
                    TaskOccurrenceEntity(
                        id = UUID.randomUUID().toString(),
                        taskId = entity.taskId,
                        ruleId = entity.id,
                        originEpochDay = epochDay,
                        scheduledEpochDay = epochDay,
                        sortOrder = taskDao.maxSortOrder(epochDay) + 1,
                        createdAtEpochMillis = System.currentTimeMillis(),
                    )
                )
                if (inserted != -1L) created++
            }
            taskDao.markExpanded(entity.id, end)
        }
        return created
    }

    /**
     * 提醒按"日期 + 任务当前版本的提醒时间"重建。
     * 完成、删除、改时间都会在下一次同步里自然对齐，不需要额外的撤销逻辑。
     */
    private suspend fun syncReminders(today: LocalDate, horizon: LocalDate) {
        val zone = ZoneId.systemDefault()
        val fromMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val toMillis = horizon.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        database.withTransaction {
            val obsolete = reminderDao.inWindow(fromMillis, toMillis).associateBy { it.id }.toMutableMap()
            val now = System.currentTimeMillis()
            reminderDao.reminderTargets(today.toEpochDay(), horizon.toEpochDay()).forEach { row ->
                val trigger = LocalDate.ofEpochDay(row.scheduledEpochDay)
                    .atStartOfDay(zone)
                    .plusMinutes(row.reminderMinuteOfDay.toLong())
                    .toInstant()
                    .toEpochMilli()
                val id = "rem:${row.occurrenceId}"
                val previous = obsolete[id]
                // 到点后系统广播可能还在排队。保留原记录，但不为已经过去的时间新建提醒。
                if (trigger <= now && previous?.triggerAtEpochMillis != trigger) return@forEach
                val reminder = ReminderEntity(
                    id = id,
                    taskId = row.taskId,
                    occurrenceId = row.occurrenceId,
                    triggerAtEpochMillis = trigger,
                    scheduled = true,
                    notificationId = row.occurrenceId.hashCode(),
                )
                if (previous != reminder) reminderDao.upsert(reminder)
                obsolete.remove(id)
            }
            obsolete.keys.chunked(900).forEach { reminderDao.deleteByIds(it) }
        }
    }

    companion object {
        /** 提前铺 45 天：足够覆盖月历整屏与"最近两周"的提醒，又不会一次写入过量。 */
        const val HORIZON_DAYS = 45
        private const val MAX_CATCH_UP_DAYS = 120
    }
}

fun RecurrenceRuleEntity.toDomain() = RecurrenceRule(
    type = type,
    anchorEpochDay = anchorEpochDay,
    intervalDays = intervalDays,
    weekdaysMask = weekdaysMask,
    monthDaysCsv = monthDaysCsv,
    planEndEpochDay = planEndEpochDay,
    effectiveFromEpochDay = effectiveFromEpochDay,
    effectiveToEpochDay = effectiveToEpochDay,
)
