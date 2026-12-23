package com.personal.timestation.model

/** 首页/月历展示用的任务卡片数据，由数据库行映射而来，不含演示数据。 */
data class TaskCard(
    val occurrenceId: String,
    val taskId: String,
    val title: String,
    val description: String?,
    val colorArgb: Int?,
    val tagId: String?,
    val tagName: String?,
    val timerMode: String,
    val timerTargetMinutes: Int?,
    val completed: Boolean,
    val repeatType: String?,
    val sortOrder: Int,
    /** null 表示待办（未安排日期）。 */
    val scheduledEpochDay: Long?,
    val originEpochDay: Long,
    /** 完成时刻；补勾时是用户选的"原完成时间"（T48）。未完成时为空。 */
    val completedAtEpochMillis: Long? = null,
    /**
     * 展示用截止日：重复任务的"整个重复计划结束日"；非重复任务恒为 null，
     * 清单不显示倒计时（第三次改进 P2/§10）。
     */
    val dueEpochDay: Long? = null,
    /** 每天提醒时刻（0..1439）；null 表示不提醒。 */
    val reminderMinuteOfDay: Int? = null,
) {
    val hasTimer: Boolean get() = timerMode != "NONE"
    val isTodo: Boolean get() = scheduledEpochDay == null
    val hasRepeat: Boolean get() = repeatType != null
    val hasDue: Boolean get() = dueEpochDay != null
    val hasReminder: Boolean get() = reminderMinuteOfDay != null

    /** 提醒时间文本，固定 HH:mm。 */
    val reminderText: String
        get() = reminderMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) } ?: ""

    /**
     * 距截止还有几天：以设备当前自然日计算，截止当天为 0。
     * 已逾期返回负数，由界面决定不显示（沿用逾期状态）。
     */
    fun daysToDue(todayEpochDay: Long): Long? = dueEpochDay?.minus(todayEpochDay)
}
