package com.personal.timestation.timer

import com.personal.timestation.data.local.TimerMode

/** 专注页可选的任务，用于关联面板；null 表示本次不关联（不计入统计）。 */
data class FocusTaskOption(
    val taskId: String,
    val title: String,
    val colorArgb: Int?,
    val tagId: String?,
    val timerMode: String,
    val timerTargetMinutes: Int?,
)

/** 计时界面的五种状态，对应 PRD 9.1 的按钮语义。 */
enum class TimerPhase { IDLE, RUNNING, PAUSED, FINISHED, RESTING }

data class FocusResult(
    val effectiveMillis: Long,
    /** 是否计入统计（关联任务且满 5 秒）。 */
    val counted: Boolean,
    /** TARGET_REACHED / MANUAL / ABNORMAL */
    val endReason: String,
    val taskTitle: String?,
)

data class FocusTimerState(
    val phase: TimerPhase = TimerPhase.IDLE,
    val mode: String = TimerMode.COUNTDOWN,
    /**
     * 当前选中的时长选项身份：25 / 35 / 自定义。
     * 与 plannedMillis 分开记录，自定义值恰好等于 25 或 35 时也能正确高亮自定义。
     */
    val durationPreset: String = DurationPreset.P25,
    val plannedMillis: Long = DEFAULT_POMODORO_MINUTES * 60_000L,
    val elapsedMillis: Long = 0L,
    val remainingMillis: Long? = DEFAULT_POMODORO_MINUTES * 60_000L,
    val taskId: String? = null,
    val taskTitle: String? = null,
    val taskColorArgb: Int? = null,
    val restRemainingMillis: Long? = null,
    val restPlannedMillis: Long = 0L,
    val result: FocusResult? = null,
    val motto: String = DEFAULT_MOTTO,
    val restMinutes: Int = DEFAULT_REST_MINUTES,
    val notice: String? = null,
    val shortFocusNoticeUntil: Long? = null,
    /** 本次自动循环中已完整完成的番茄轮数（第二次改进 P10）。 */
    val completedRounds: Int = 0,
    /** 本次循环开始时固定的番茄时长；运行中修改全局设置不影响当前循环。 */
    val loopPlannedMillis: Long = 0L,
) {
    val isActive: Boolean get() = phase == TimerPhase.RUNNING || phase == TimerPhase.PAUSED
    val isInProgress: Boolean get() = isActive || phase == TimerPhase.RESTING
    val linked: Boolean get() = taskId != null

    /**
     * 本次循环已累计的有效专注时长：已完成轮次 × 循环时长 + 当前轮已专注时长。
     * 休息阶段不计入当前轮（elapsedMillis 仍是上一轮的值，已计入 completedRounds）。
     */
    val loopFocusMillis: Long
        get() {
            val finished = completedRounds.toLong() * loopPlannedMillis
            val current = if (phase == TimerPhase.RUNNING || phase == TimerPhase.PAUSED) {
                elapsedMillis
            } else {
                0L
            }
            return finished + current
        }

    /**
     * 点"结束"是否需要二次确认：实际专注超过 5 秒（第三次改进 P8）。
     * 使用有效累计量，不用剩余倒计时或四舍五入后的显示秒数；与统计门槛（≥5 秒）分开判断。
     */
    val requiresFinishConfirm: Boolean get() = loopFocusMillis > FINISH_CONFIRM_THRESHOLD_MILLIS

    companion object {
        /** 结束确认阈值：严格大于 5,000ms 才弹确认。 */
        const val FINISH_CONFIRM_THRESHOLD_MILLIS = 5_000L
        const val DEFAULT_POMODORO_MINUTES = 25
        const val DEFAULT_REST_MINUTES = 5
        const val DEFAULT_MOTTO = "把注意力，留给眼前这一件事。"
    }
}

object DurationPreset {
    const val P25 = "P25"
    const val P35 = "P35"
    const val CUSTOM = "CUSTOM"
}

object FocusEndReason {
    const val TARGET_REACHED = "TARGET_REACHED"
    const val MANUAL = "MANUAL"
    const val ABNORMAL = "ABNORMAL"
}
