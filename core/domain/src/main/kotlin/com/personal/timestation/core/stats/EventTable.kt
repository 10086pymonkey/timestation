package com.personal.timestation.core.stats

/** 事件统计的一行。非计时任务也可以只有天数、没有专注时长。 */
data class EventStatItem(
    val taskId: String,
    val title: String,
    val tagId: String?,
    val tagName: String?,
    val timed: Boolean,
    val days: Int,
    val millis: Long,
    val isDeleted: Boolean = false,
)

enum class EventSortField { DAYS, MILLIS, TITLE }

/** 分组方式单一枚举：不分组或按标签。 */
enum class EventGroupMode { NONE, TAG }

data class EventSort(
    val groupMode: EventGroupMode = EventGroupMode.NONE,
    val field: EventSortField = EventSortField.MILLIS,
    val ascending: Boolean = false,
) {
    val groupByTag: Boolean get() = groupMode == EventGroupMode.TAG

    companion object {
        val Default = EventSort()
    }
}

/** 分组结果。按标签时 groupId 为 tagId。 */
data class EventGroup(
    val tagId: String?,
    val title: String,
    val items: List<EventStatItem>,
    val subtotalMillis: Long,
    val groupId: String? = tagId,
)

/** 事件统计的纯规则：三维组合、标签小计、同任务一条。 */
object EventTable {

    fun build(items: List<EventStatItem>, sort: EventSort): List<EventGroup> {
        // 同一任务在输入里只出现一次；仓库若给重复行，先合并，避免独立重复计划被标题错误合并。
        val merged = items.groupBy { it.taskId }.map { (_, rows) ->
            val first = rows.first()
            first.copy(days = rows.maxOf { it.days }, millis = rows.sumOf { it.millis })
        }
        val comparator = itemComparator(sort)
        return when (sort.groupMode) {
            EventGroupMode.TAG -> merged.groupBy { it.tagId }.map { (tagId, rows) ->
                EventGroup(
                    tagId = tagId,
                    title = rows.first().tagName ?: "未分类",
                    items = rows.sortedWith(comparator),
                    subtotalMillis = rows.sumOf { it.millis },
                    groupId = tagId,
                )
            }.sortedWith(
                compareByDescending<EventGroup> { it.subtotalMillis }.thenBy { it.title }
            )

            EventGroupMode.NONE ->
            listOf(
                EventGroup(
                    tagId = null,
                    title = "全部任务",
                    items = merged.sortedWith(comparator),
                    subtotalMillis = merged.sumOf { it.millis },
                )
            )
        }
    }

    private fun itemComparator(sort: EventSort): Comparator<EventStatItem> {
        val base = when (sort.field) {
            EventSortField.DAYS -> compareBy<EventStatItem> { it.days }
            EventSortField.MILLIS -> compareBy { it.millis }
            EventSortField.TITLE -> compareBy { it.title }
        }.thenBy { it.title }
        return if (sort.ascending) base else base.reversed()
    }
}
