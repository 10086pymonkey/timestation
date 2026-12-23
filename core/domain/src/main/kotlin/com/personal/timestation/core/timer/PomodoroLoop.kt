package com.personal.timestation.core.timer

/**
 * 番茄自动循环的休息规则（第二次改进 P10/P16 用户确认规则）：
 * 每轮专注结束后休息 5 分钟；每完成 4 轮后改为休息 15 分钟；休息结束自动开始下一轮。
 * 休息不产生专注时长或次数；提前结束的轮次不计入完成轮数。
 */
object PomodoroLoop {

    /** 普通轮后的短休息分钟数。 */
    const val SHORT_REST_MINUTES = 5

    /** 每完成 4 轮后的长休息分钟数。 */
    const val LONG_REST_MINUTES = 15

    /** 触发长休息的完成轮数周期。 */
    const val ROUNDS_PER_LONG_REST = 4

    /**
     * 完成 [completedRounds] 轮之后的休息时长：
     * 第 1/2/3/5/6/7 轮后休息 5 分钟，第 4/8…（4 的倍数）轮后休息 15 分钟。
     */
    fun restMinutesAfter(completedRounds: Int): Int =
        if (completedRounds > 0 && completedRounds % ROUNDS_PER_LONG_REST == 0) {
            LONG_REST_MINUTES
        } else {
            SHORT_REST_MINUTES
        }
}
