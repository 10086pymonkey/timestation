package com.personal.timestation.core.month

/**
 * 月历一格里的任务条目。这里只放排序真正需要的字段，
 * 界面把自己的模型映射过来即可，规则不必抄在 Composable 里。
 */
data class MonthCellItem(
    val occurrenceId: String,
    val completed: Boolean,
    val scheduledEpochDay: Long,
    val sortOrder: Int,
    val title: String,
)

/**
 * 日期格内的固定顺序（PRD 8.2）：逾期红在前 → 未逾期未完成 → 已完成绿在后。
 * 同组内保持用户拖动出来的顺序，最后才用标题兜底，保证排序稳定。
 */
object MonthCellOrder {

    fun sorted(items: List<MonthCellItem>, todayEpochDay: Long): List<MonthCellItem> =
        items.sortedWith(
            compareBy(
                { groupOf(it, todayEpochDay) },
                { it.sortOrder },
                { it.title },
            )
        )

    /** 0 = 已逾期，1 = 未逾期未完成，2 = 已完成。 */
    fun groupOf(item: MonthCellItem, todayEpochDay: Long): Int = when {
        item.completed -> 2
        item.scheduledEpochDay < todayEpochDay -> 0
        else -> 1
    }

    /** 当天是否标红（PRD 7.1）：重复与非重复都只看向自己这一天的安排日是否已过。 */
    fun isOverdue(item: MonthCellItem, todayEpochDay: Long): Boolean =
        !item.completed && item.scheduledEpochDay < todayEpochDay
}
