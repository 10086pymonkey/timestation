package com.personal.timestation.core.timer

import java.time.Instant

/**
 * 单调时钟抽象。实现必须提供不受用户修改系统时间影响的流逝毫秒数（安卓为 elapsedRealtime）。
 * 计时事实只来自这里，界面刷新只负责显示。
 */
fun interface MonotonicClock {
    fun elapsedRealtimeMillis(): Long
}

/** 当前使用系统墙上时钟的时刻，仅用于把单调时间换算成可读的日期时间。 */
fun interface WallClock {
    fun now(): Instant
}

enum class TimerRunState { IDLE, RUNNING, PAUSED, FINISHED }

data class TimerResult(
    val elapsedMillis: Long,
    val reachedTarget: Boolean,
)

/**
 * 纯 Kotlin 计时内核：正计时与倒计时共用一个累加器。
 *
 * 规则：
 * - 暂停区间不计入 [elapsedMillis]。
 * - 倒计时到期按目标值截断，回调晚到不会把多余时间算作专注。
 * - 结束只产出时长，不涉及任务完成状态。
 */
class TimerEngine(
    private val clock: MonotonicClock,
    private val targetMillis: Long = 0L,
) {
    private var accumulatedMillis: Long = 0L
    private var runningSince: Long? = null

    var state: TimerRunState = TimerRunState.IDLE
        private set

    val hasTarget: Boolean get() = targetMillis > 0L

    fun start() {
        if (state == TimerRunState.RUNNING) return
        accumulatedMillis = 0L
        runningSince = clock.elapsedRealtimeMillis()
        state = TimerRunState.RUNNING
    }

    fun pause() {
        if (state != TimerRunState.RUNNING) return
        accumulatedMillis = elapsedMillis()
        runningSince = null
        state = TimerRunState.PAUSED
    }

    fun resume() {
        if (state != TimerRunState.PAUSED) return
        runningSince = clock.elapsedRealtimeMillis()
        state = TimerRunState.RUNNING
    }

    fun finish(): TimerResult {
        val total = elapsedMillis()
        accumulatedMillis = total
        runningSince = null
        state = TimerRunState.FINISHED
        return TimerResult(total, hasTarget && total >= targetMillis)
    }

    fun elapsedMillis(): Long {
        val total = rawElapsedMillis()
        return if (hasTarget) total.coerceAtMost(targetMillis) else total
    }

    /**
     * 未经目标截断的实际流逝。结算时用它判断回调晚到了多久，
     * 从而把记录结束时刻拉回到目标时刻（PRD 7.1：回调延迟不算专注）。
     */
    fun rawElapsedMillis(): Long {
        val running = runningSince?.let { clock.elapsedRealtimeMillis() - it } ?: 0L
        return accumulatedMillis + running.coerceAtLeast(0L)
    }

    fun remainingMillis(): Long? =
        if (hasTarget) (targetMillis - elapsedMillis()).coerceAtLeast(0L) else null

    fun isExpired(): Boolean = hasTarget && elapsedMillis() >= targetMillis
}
