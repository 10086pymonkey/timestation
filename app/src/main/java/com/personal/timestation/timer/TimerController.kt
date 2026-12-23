package com.personal.timestation.timer

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.room.withTransaction
import com.personal.timestation.core.focus.FocusValidityPolicy
import com.personal.timestation.core.timer.MonotonicClock
import com.personal.timestation.core.timer.PomodoroLoop
import com.personal.timestation.core.timer.TimerEngine
import com.personal.timestation.core.timer.WallClock
import com.personal.timestation.data.local.AppDatabase
import com.personal.timestation.data.local.FocusDao
import com.personal.timestation.data.local.FocusSegmentEntity
import com.personal.timestation.data.local.FocusSessionEntity
import com.personal.timestation.data.local.SessionState
import com.personal.timestation.data.local.TimerCheckpointDao
import com.personal.timestation.data.local.TimerCheckpointEntity
import com.personal.timestation.data.local.TimerMode
import com.personal.timestation.data.repository.SettingsRepository
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 计时唯一入口。规则汇总：
 * - 计时事实只来自 `TimerEngine`（单调时钟）+ 数据库三处持久化，界面只读状态（T06/T37）；
 * - 结算以数据库会话状态为幂等闸门，服务循环与到点闹钟同时到达也只写一次（T38）；
 * - 每 30 秒心跳，进程被杀或重启后按最后一次心跳自动结算为「异常中断」（T42/D06）；
 * - 休息只存检查点，不建会话、不计时长（T41）；
 * - 结束只保存时长，绝不修改任务的完成状态（PRD 9.2）。
 */
class TimerController(
    context: Context,
    private val database: AppDatabase,
    private val focusDao: FocusDao,
    private val checkpointDao: TimerCheckpointDao,
    private val settingsRepository: SettingsRepository,
    private val clock: MonotonicClock = MonotonicClock { SystemClock.elapsedRealtime() },
    private val wall: WallClock = WallClock { Instant.now() },
    /** 仅测试用：关掉前台服务、闹钟与通知，只验证计时事实与结算。 */
    private val systemIntegration: Boolean = true,
) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(FocusTimerState())
    val state: StateFlow<FocusTimerState> = _state.asStateFlow()

    private var engine: TimerEngine? = null
    private var sessionId: String? = null

    /** 当前运行片段开始时引擎的累计值，用来算片段长度（扣除此前暂停）。 */
    private var segmentBaseMillis: Long = 0L
    private var openSegmentStartEpoch: Long? = null

    private var ticker: Job? = null
    private var lastBeatAtElapsed: Long = 0L
    private var restUntilEpoch: Long? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** 冷启动时对齐一次：读取设置、结算被中断的计时、恢复休息倒计时。 */
    suspend fun restore() = mutex.withLock {
        val restMinutes = settingsRepository.restMinutes()
        val motto = settingsRepository.motto() ?: FocusTimerState.DEFAULT_MOTTO
        val customMinutes = settingsRepository.customMinutes()
        _state.update { current ->
            if (current.isActive) {
                current.copy(restMinutes = restMinutes, motto = motto)
            } else {
                // 未开始的界面按已保存的自定义番茄时长显示，不回到固定 25 分钟。
                val planned = customMinutes * 60_000L
                current.copy(
                    restMinutes = restMinutes,
                    motto = motto,
                    plannedMillis = planned,
                    remainingMillis = planned,
                )
            }
        }

        if (sessionId != null) return@withLock

        val checkpoint = checkpointDao.load()
        if (checkpoint == null) {
            settleStraySessions()
            return@withLock
        }
        when (checkpoint.state) {
            SessionState.RUNNING, SessionState.PAUSED -> settleFromCheckpoint(checkpoint)
            SessionState.FINISHED -> restoreFinished(checkpoint)
            else -> checkpointDao.clear()
        }
    }

    /** 休息是同一轮循环的一部分，结束后才能重新关联。 */
    suspend fun attachTask(option: FocusTaskOption?): Boolean = mutex.withLock {
        if (_state.value.isInProgress) return@withLock false
        if (option != null &&
            !database.taskDao().canLinkFocusTask(option.taskId, epochDayOf(wall.now().toEpochMilli()))
        ) {
            return@withLock false
        }
        _state.update {
            it.withNewRound {
                it.copy(
                    taskId = option?.taskId,
                    taskTitle = option?.title,
                    taskColorArgb = option?.colorArgb,
                )
            }
        }
        true
    }

    /** 删除或恢复备份后，清理未开始计时的失效关联。 */
    suspend fun clearUnavailableTask() = mutex.withLock {
        val current = _state.value
        val taskId = current.taskId ?: return@withLock
        if (!current.isInProgress &&
            !database.taskDao().canLinkFocusTask(taskId, epochDayOf(wall.now().toEpochMilli()))
        ) {
            _state.update { it.copy(taskId = null, taskTitle = null, taskColorArgb = null) }
        }
    }

    fun setMode(mode: String) {
        _state.update {
            if (it.isInProgress) return@update it
            val planned = if (mode == TimerMode.COUNTDOWN) defaultPlanned(it) else 0L
            it.withNewRound {
                it.copy(
                    mode = mode,
                    plannedMillis = planned,
                    remainingMillis = if (mode == TimerMode.COUNTDOWN) planned else null,
                    elapsedMillis = 0L,
                    result = null,
                )
            }
        }
    }

    /**
     * 设置本轮时长。[preset] 是选项身份（25/35/自定义），不传时按数值推断。
     * 自定义值等于 25 或 35 时，只有显式传入 CUSTOM 才会高亮自定义项。
     */
    fun setPomodoroMinutes(minutes: Int, preset: String? = null) {
        val planned = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES) * 60_000L
        val resolved = preset ?: when (planned / 60_000L) {
            25L -> DurationPreset.P25
            35L -> DurationPreset.P35
            else -> DurationPreset.CUSTOM
        }
        _state.update {
            if (it.isInProgress) return@update it
            it.withNewRound {
                it.copy(
                    plannedMillis = planned,
                    remainingMillis = planned,
                    elapsedMillis = 0L,
                    durationPreset = resolved,
                )
            }
        }
    }

    /**
     * 已结束的一轮上改动时长/模式/关联任务，等于开始新的一轮准备：
     * 回到未开始，不让上一次的结果继续挂在界面上（否则会出现"本次专注 0 秒"这种误导）。
     */
    private inline fun FocusTimerState.withNewRound(
        block: (FocusTimerState) -> FocusTimerState,
    ): FocusTimerState {
        val base = if (phase == TimerPhase.FINISHED || phase == TimerPhase.RESTING) {
            copy(
                phase = TimerPhase.IDLE,
                result = null,
                notice = null,
                elapsedMillis = 0L,
                restRemainingMillis = null,
                restPlannedMillis = 0L,
            )
        } else {
            this
        }
        return block(base)
    }

    fun setMotto(text: String) {
        _state.update { it.copy(motto = text) }
    }

    suspend fun persistMotto(text: String) {
        settingsRepository.setMotto(text)
        _state.update { it.copy(motto = text) }
    }

    suspend fun persistRestMinutes(minutes: Int) {
        val value = minutes.coerceIn(MIN_REST_MINUTES, MAX_REST_MINUTES)
        settingsRepository.setRestMinutes(value)
        _state.update { it.copy(restMinutes = value) }
    }

    /** 开始一次专注。同一时间只允许一个；由用户发起时开启新的自动循环（轮次从头计）。 */
    suspend fun start() {
        mutex.withLock { startLocked(continueLoop = false) }
    }

    /**
     * 开始一轮专注。[continueLoop] 为 true 表示由休息结束自动触发的下一轮：
     * 沿用循环开始时固定的时长与任务，轮次计数继续；为 false 表示用户重新开始的循环。
     */
    private suspend fun startLocked(continueLoop: Boolean) {
        val current = _state.value
        if (current.isActive || (current.isInProgress && !continueLoop)) return
        settleStraySessions()

        val nowWall = wall.now().toEpochMilli()
        val nowElapsed = clock.elapsedRealtimeMillis()
        val planned = if (current.mode == TimerMode.COUNTDOWN) {
            // 循环内的后续轮次固定使用循环开始时的时长；新循环按当前选择启动。
            if (continueLoop && current.loopPlannedMillis > 0L) current.loopPlannedMillis else current.plannedMillis
        } else {
            0L
        }
        val id = UUID.randomUUID().toString()
        val todayEpochDay = epochDayOf(nowWall)

        val session = FocusSessionEntity(
            id = id,
            taskId = current.taskId,
            mode = current.mode,
            plannedMillis = planned,
            state = SessionState.RUNNING,
            startedAtEpochMillis = nowWall,
            effectiveMillis = 0L,
            taskTitleSnapshot = current.taskTitle,
            createdAtEpochMillis = nowWall,
            attributionEpochDay = todayEpochDay,
        )
        val checkpoint = TimerCheckpointEntity(
            sessionId = id,
            taskId = current.taskId,
            mode = current.mode,
            plannedMillis = planned,
            state = SessionState.RUNNING,
            startedAtEpochMillis = nowWall,
            startedAtElapsedRealtime = nowElapsed,
            accumulatedMillis = 0L,
            lastResumedElapsedRealtime = nowElapsed,
            lastResumedEpochMillis = nowWall,
            updatedAtEpochMillis = nowWall,
            lastHeartbeatEpochMillis = nowWall,
            lastHeartbeatElapsedRealtime = nowElapsed,
            restPlannedMillis = nextRestMinutes(current.completedRounds) * 60_000L,
        )

        val started = database.withTransaction {
            if (current.taskId != null && !database.taskDao().canLinkFocusTask(current.taskId, todayEpochDay)) {
                if (continueLoop) checkpointDao.clear()
                return@withTransaction false
            }
            focusDao.insertSession(session)
            checkpointDao.save(checkpoint)
            true
        }
        if (!started) {
            if (continueLoop) {
                releaseResources()
                cancelProgressNotification()
            }
            _state.update {
                it.withNewRound { state ->
                    state.copy(
                        taskId = null,
                        taskTitle = null,
                        taskColorArgb = null,
                        remainingMillis = state.plannedMillis.takeIf { state.mode == TimerMode.COUNTDOWN },
                        completedRounds = 0,
                        loopPlannedMillis = 0L,
                    )
                }
            }
            return
        }

        sessionId = id
        engine = TimerEngine(clock, planned).apply { start() }
        segmentBaseMillis = 0L
        openSegmentStartEpoch = nowWall
        lastBeatAtElapsed = nowElapsed
        restUntilEpoch = null

        _state.update {
            it.copy(
                phase = TimerPhase.RUNNING,
                elapsedMillis = 0L,
                remainingMillis = if (planned > 0) planned else null,
                result = null,
                notice = null,
                shortFocusNoticeUntil = null,
                restRemainingMillis = null,
                restPlannedMillis = 0L,
                completedRounds = if (continueLoop) it.completedRounds else 0,
                loopPlannedMillis = if (continueLoop) it.loopPlannedMillis else planned,
            )
        }
        acquireWakeLock()
        startService()
        updateProgressNotification()
        if (planned > 0) scheduleAlarm(nowWall + planned)
        startTicker()
    }

    suspend fun pause() {
        mutex.withLock {
            if (_state.value.phase != TimerPhase.RUNNING) return@withLock
            val running = engine ?: return@withLock
            running.pause()
            val effective = running.elapsedMillis()
            closeOpenSegment(effective)

            val id = sessionId
            if (id != null) {
                focusDao.session(id)?.let { session ->
                    if (session.state == SessionState.RUNNING) {
                        focusDao.updateSession(session.copy(state = SessionState.PAUSED, effectiveMillis = effective))
                    }
                }
                checkpointDao.load()?.let { checkpoint ->
                    checkpointDao.save(
                        checkpoint.copy(
                            state = SessionState.PAUSED,
                            accumulatedMillis = effective,
                            lastResumedElapsedRealtime = null,
                            lastResumedEpochMillis = null,
                            updatedAtEpochMillis = wall.now().toEpochMilli(),
                        )
                    )
                }
            }
            cancelAlarm()
            releaseWakeLock()
            _state.update {
                it.copy(phase = TimerPhase.PAUSED, elapsedMillis = effective, remainingMillis = running.remainingMillis())
            }
            updateProgressNotification()
        }
    }

    suspend fun resume() {
        mutex.withLock {
            if (_state.value.phase != TimerPhase.PAUSED) return@withLock
            val running = engine ?: return@withLock
            running.resume()
            val nowWall = wall.now().toEpochMilli()
            val nowElapsed = clock.elapsedRealtimeMillis()
            segmentBaseMillis = running.elapsedMillis()
            openSegmentStartEpoch = nowWall
            lastBeatAtElapsed = nowElapsed

            sessionId?.let { id ->
                focusDao.session(id)?.let { session ->
                    if (session.state == SessionState.PAUSED) {
                        focusDao.updateSession(session.copy(state = SessionState.RUNNING))
                    }
                }
                checkpointDao.load()?.let { checkpoint ->
                    checkpointDao.save(
                        checkpoint.copy(
                            state = SessionState.RUNNING,
                            lastResumedElapsedRealtime = nowElapsed,
                            lastResumedEpochMillis = nowWall,
                            lastHeartbeatEpochMillis = nowWall,
                            lastHeartbeatElapsedRealtime = nowElapsed,
                            updatedAtEpochMillis = nowWall,
                        )
                    )
                }
            }
            acquireWakeLock()
            startService()
            val remaining = running.remainingMillis()
            if (remaining != null && remaining > 0) {
                scheduleAlarm(nowWall + remaining)
            }
            _state.update {
                it.copy(phase = TimerPhase.RUNNING, elapsedMillis = running.elapsedMillis(), remainingMillis = remaining)
            }
            updateProgressNotification()
            startTicker()
        }
    }

    /** 提前结束：终止整个循环，结算尚未结算的实际专注片段，页面立即回到未开始状态。 */
    suspend fun finish() = mutex.withLock {
        if (!_state.value.isInProgress) return@withLock
        val result = settleLocked(FocusEndReason.MANUAL)
        val shortFocus = result?.let {
            it.endReason == FocusEndReason.MANUAL && !it.counted &&
                it.effectiveMillis < FocusValidityPolicy.MIN_EFFECTIVE_MILLIS
        } == true
        // 结束后取消一切自动流程：休息、闹钟、服务与通知全部回收。
        releaseResources()
        cancelProgressNotification()
        checkpointDao.clear()
        _state.update {
            it.copy(
                phase = TimerPhase.IDLE,
                elapsedMillis = 0L,
                remainingMillis = if (it.mode == TimerMode.COUNTDOWN) it.plannedMillis else null,
                result = null,
                notice = null,
                shortFocusNoticeUntil = if (shortFocus) android.os.SystemClock.elapsedRealtime() + 2_000 else null,
                restRemainingMillis = null,
                restPlannedMillis = 0L,
                completedRounds = 0,
            )
        }
    }

    /** 到点闹钟回调。进程可能刚被拉起，先恢复再结算。 */
    suspend fun onTargetAlarm() {
        mutex.withLock {
            if (_state.value.phase == TimerPhase.RESTING) {
                finishRestWithNotice()
                return@withLock
            }
            if (sessionId == null) {
                // 进程已被回收：按检查点判断是"休息到点"还是"专注到点"。
                val checkpoint = checkpointDao.load()
                if (checkpoint?.restUntilEpochMillis != null) {
                    checkpointDao.save(
                        checkpoint.copy(
                            restStartedAtEpochMillis = null,
                            restUntilEpochMillis = null,
                            updatedAtEpochMillis = wall.now().toEpochMilli(),
                        )
                    )
                    _state.update { it.copy(phase = TimerPhase.IDLE, restRemainingMillis = null) }
                    notifyDone("休息结束", "休息不计入专注时长，准备好就开始下一轮")
                    return@withLock
                }
                if (checkpoint != null &&
                    (checkpoint.state == SessionState.RUNNING || checkpoint.state == SessionState.PAUSED)
                ) {
                    settleFromCheckpoint(checkpoint)
                }
                return@withLock
            }
            if (_state.value.phase == TimerPhase.PAUSED) return@withLock
            settleLocked(FocusEndReason.TARGET_REACHED)
        }
    }

    /** 每完成 4 轮改为长休息 15 分钟，其余轮后休息 5 分钟（第二轮改进确认规则）。 */
    private fun nextRestMinutes(completedRounds: Int): Int =
        PomodoroLoop.restMinutesAfter(completedRounds)

    suspend fun skipRest() {
        mutex.withLock {
            if (_state.value.phase != TimerPhase.RESTING) return@withLock
            endRest()
            cancelAlarm()
            // 用户跳过休息：立即自动开始下一轮（沿用循环时长与任务）。
            startLocked(continueLoop = true)
        }
    }

    /** 重置回未开始，保留关联任务与时长选择。 */
    suspend fun reset() {
        mutex.withLock {
            if (_state.value.isActive) return@withLock
            checkpointDao.clear()
            sessionId = null
            engine = null
            restUntilEpoch = null
            stopService()
            _state.update {
                it.copy(
                    phase = TimerPhase.IDLE,
                    elapsedMillis = 0L,
                    remainingMillis = if (it.mode == TimerMode.COUNTDOWN) it.plannedMillis else null,
                    result = null,
                    notice = null,
                    restRemainingMillis = null,
                    restPlannedMillis = 0L,
                    completedRounds = 0,
                    loopPlannedMillis = 0L,
                )
            }
            cancelProgressNotification()
        }
    }

    // ---- 结算 ----

    private suspend fun settleLocked(reason: String): FocusResult? {
        val running = engine ?: return null
        val id = sessionId ?: return null
        val session = focusDao.session(id) ?: return null
        if (session.state != SessionState.RUNNING && session.state != SessionState.PAUSED) return null

        val rawElapsed = running.rawElapsedMillis()
        // 倒计时走到预定结束点就算满额：到点闹钟按墙上时间触发，单调时钟可能差几毫秒，
        // 不能让一次完整的番茄因为 2 毫秒的读数差被判成"不足 60 秒"。
        val reachedTarget = session.plannedMillis > 0 &&
            (reason == FocusEndReason.TARGET_REACHED || rawElapsed >= session.plannedMillis)
        val effective = if (reachedTarget) session.plannedMillis else rawElapsed
        val nowWall = wall.now().toEpochMilli()
        val late = (rawElapsed - effective).coerceAtLeast(0L)
        val endedAt = nowWall - late
        val endReason = if (reachedTarget) FocusEndReason.TARGET_REACHED else reason

        closeOpenSegment(effective)
        val valid = FocusValidityPolicy.isValid(session.taskId, effective)

        database.withTransaction {
            focusDao.updateSession(
                session.copy(
                    state = SessionState.FINISHED,
                    endedAtEpochMillis = endedAt,
                    effectiveMillis = effective,
                    endReason = endReason,
                    valid = valid,
                )
            )
            checkpointDao.load()?.let { checkpoint ->
                checkpointDao.save(
                    checkpoint.copy(
                        state = SessionState.FINISHED,
                        accumulatedMillis = effective,
                        lastResumedElapsedRealtime = null,
                        lastResumedEpochMillis = null,
                        updatedAtEpochMillis = nowWall,
                    )
                )
            }
        }

        val result = FocusResult(effective, valid, endReason, session.taskTitleSnapshot ?: _state.value.taskTitle)
        if (reason == FocusEndReason.MANUAL) {
            notifyDone(doneTitle(result.taskTitle, endReason), doneText(effective, valid))
            return result
        }

        releaseResources()
        if (endReason == FocusEndReason.TARGET_REACHED) {
            // 完整番茄：自动进入休息，休息结束后自动开始下一轮（第二次改进 P10）。
            // 轮次计数只认到时完成的轮；每完成 4 轮改为 15 分钟长休息。
            val rounds = _state.value.completedRounds + 1
            val rest = nextRestMinutes(rounds)
            val nowWall2 = wall.now().toEpochMilli()
            val until = nowWall2 + rest * 60_000L
            restUntilEpoch = until
            checkpointDao.load()?.let { checkpoint ->
                checkpointDao.save(
                    checkpoint.copy(
                        restStartedAtEpochMillis = nowWall2,
                        restUntilEpochMillis = until,
                        restPlannedMillis = rest * 60_000L,
                        updatedAtEpochMillis = nowWall2,
                    )
                )
            }
            _state.update {
                it.copy(
                    phase = TimerPhase.RESTING,
                    elapsedMillis = effective,
                    remainingMillis = null,
                    completedRounds = rounds,
                    restRemainingMillis = rest * 60_000L,
                    restPlannedMillis = rest * 60_000L,
                    result = result,
                    notice = null,
                )
            }
            scheduleAlarm(until)
            startTicker()
            notifyDone(
                doneTitle(session.taskTitleSnapshot ?: _state.value.taskTitle, endReason),
                "本轮完成，休息 ${rest} 分钟后自动开始下一轮",
            )
        } else {
            _state.update {
                it.copy(
                    phase = TimerPhase.FINISHED,
                    elapsedMillis = effective,
                    remainingMillis = null,
                    result = result,
                    notice = null,
                )
            }
            notifyDone(
                doneTitle(session.taskTitleSnapshot ?: _state.value.taskTitle, endReason),
                doneText(effective, valid),
            )
        }
        return result
    }

    /**
     * 冷启动结算：按最后一次心跳保存时长，标记 ABNORMAL（D06）。
     * 不按墙上时间补算中断期间，宁可少算也不虚增。
     */
    private suspend fun settleFromCheckpoint(checkpoint: TimerCheckpointEntity) {
        val session = focusDao.session(checkpoint.sessionId)
        if (session == null) {
            checkpointDao.clear()
            return
        }
        if (session.state == SessionState.FINISHED) {
            checkpointDao.clear()
            return
        }

        val effective = if (session.plannedMillis > 0) {
            minOf(checkpoint.accumulatedMillis, session.plannedMillis)
        } else {
            checkpoint.accumulatedMillis
        }
        val persistedTotal = focusDao.segmentsOf(session.id).sumOf {
            (it.endEpochMillis - it.startEpochMillis).coerceAtLeast(0L)
        }
        val missing = (effective - persistedTotal).coerceAtLeast(0L)
        val tailEnd = if (checkpoint.lastHeartbeatEpochMillis > 0) {
            checkpoint.lastHeartbeatEpochMillis
        } else {
            session.startedAtEpochMillis + effective
        }
        val valid = FocusValidityPolicy.isValid(session.taskId, effective)

        database.withTransaction {
            if (missing > 0) {
                focusDao.insertSegments(
                    listOf(
                        FocusSegmentEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = session.id,
                            startEpochMillis = tailEnd - missing,
                            endEpochMillis = tailEnd,
                        )
                    )
                )
            }
            focusDao.updateSession(
                session.copy(
                    state = SessionState.FINISHED,
                    endedAtEpochMillis = tailEnd,
                    effectiveMillis = effective,
                    endReason = FocusEndReason.ABNORMAL,
                    valid = valid,
                )
            )
            checkpointDao.clear()
        }
        cancelProgressNotification()
        stopService()
        releaseWakeLock()

        _state.update {
            it.copy(
                phase = TimerPhase.FINISHED,
                elapsedMillis = effective,
                remainingMillis = null,
                taskId = session.taskId,
                taskTitle = session.taskTitleSnapshot ?: _state.value.taskTitle,
                result = FocusResult(effective, valid, FocusEndReason.ABNORMAL, session.taskTitleSnapshot),
                notice = "上次计时被系统中断，已按最后一次记录保存",
            )
        }
    }

    /** 检查点缺失但数据库里还有未结算会话（极端情况）：按会话自身数据结算，不丢记录。 */
    private suspend fun settleStraySessions() {
        val strays = focusDao.unsettledSessions()
        if (strays.isEmpty()) return
        for (session in strays) {
            val effective = if (session.plannedMillis > 0) {
                minOf(session.effectiveMillis, session.plannedMillis)
            } else {
                session.effectiveMillis
            }
            val endedAt = session.startedAtEpochMillis + effective
            if (effective > 0) {
                focusDao.insertSegments(
                    listOf(
                        FocusSegmentEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = session.id,
                            startEpochMillis = session.startedAtEpochMillis,
                            endEpochMillis = endedAt,
                        )
                    )
                )
            }
            focusDao.updateSession(
                session.copy(
                    state = SessionState.FINISHED,
                    endedAtEpochMillis = endedAt,
                    effectiveMillis = effective,
                    endReason = FocusEndReason.ABNORMAL,
                    valid = FocusValidityPolicy.isValid(session.taskId, effective),
                )
            )
        }
        checkpointDao.clear()
        cancelProgressNotification()
        stopService()
    }

    private suspend fun restoreFinished(checkpoint: TimerCheckpointEntity) {
        val session = focusDao.session(checkpoint.sessionId)
        val until = checkpoint.restUntilEpochMillis
        val nowWall = wall.now().toEpochMilli()
        val result = session?.let {
            FocusResult(
                effectiveMillis = it.effectiveMillis,
                counted = it.valid,
                endReason = it.endReason ?: FocusEndReason.MANUAL,
                taskTitle = it.taskTitleSnapshot,
            )
        }
        if (until != null && until > nowWall) {
            restUntilEpoch = until
            _state.update {
                it.copy(
                    phase = TimerPhase.RESTING,
                    taskId = session?.taskId,
                    taskTitle = session?.taskTitleSnapshot ?: it.taskTitle,
                    elapsedMillis = session?.effectiveMillis ?: 0L,
                    remainingMillis = null,
                    result = result,
                    restRemainingMillis = until - nowWall,
                    restPlannedMillis = checkpoint.restPlannedMillis,
                )
            }
            startTicker()
            return
        }
        if (until != null) endRest()
        _state.update {
            it.copy(
                phase = if (result != null) TimerPhase.FINISHED else TimerPhase.IDLE,
                taskId = session?.taskId,
                taskTitle = session?.taskTitleSnapshot ?: it.taskTitle,
                elapsedMillis = session?.effectiveMillis ?: 0L,
                remainingMillis = null,
                result = result,
                notice = if (until != null) "休息已结束，可以开始下一轮" else null,
            )
        }
    }

    // ---- 片段与心跳 ----

    private suspend fun closeOpenSegment(effectiveNow: Long) {
        val start = openSegmentStartEpoch ?: return
        val duration = (effectiveNow - segmentBaseMillis).coerceAtLeast(0L)
        if (duration > 0) {
            focusDao.insertSegments(
                listOf(
                    FocusSegmentEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId ?: return,
                        startEpochMillis = start,
                        endEpochMillis = start + duration,
                    )
                )
            )
        }
        openSegmentStartEpoch = null
    }

    private fun releaseResources() {
        ticker?.cancel()
        ticker = null
        cancelAlarm()
        stopService()
        releaseWakeLock()
        sessionId = null
        engine = null
        openSegmentStartEpoch = null
        restUntilEpoch = null
    }

    // ---- 循环 ----

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                when (_state.value.phase) {
                    TimerPhase.RUNNING -> tickRunning()
                    TimerPhase.RESTING -> tickRest()
                    else -> break
                }
                delay(TICK_INTERVAL_MILLIS)
            }
        }
    }

    private suspend fun tickRunning() {
        val running = engine ?: return
        val elapsed = running.elapsedMillis()
        val remaining = running.remainingMillis()
        _state.update {
            if (engine === running && it.phase == TimerPhase.RUNNING) {
                it.copy(elapsedMillis = elapsed, remainingMillis = remaining)
            } else {
                it
            }
        }

        val nowElapsed = clock.elapsedRealtimeMillis()
        if (nowElapsed - lastBeatAtElapsed >= HEARTBEAT_INTERVAL_MILLIS) {
            lastBeatAtElapsed = nowElapsed
            runCatching {
                checkpointDao.beat(
                    accumulatedMillis = elapsed,
                    elapsedRealtime = nowElapsed,
                    epochMillis = wall.now().toEpochMilli(),
                )
            }
        }
        if (running.isExpired()) {
            scope.launch {
                mutex.withLock {
                    if (engine === running && _state.value.phase == TimerPhase.RUNNING) {
                        settleLocked(FocusEndReason.TARGET_REACHED)
                    }
                }
            }
        }
    }

    private suspend fun tickRest() {
        val until = restUntilEpoch ?: return
        val remaining = until - wall.now().toEpochMilli()
        if (remaining <= 0) {
            scope.launch {
                mutex.withLock {
                    if (restUntilEpoch == until && _state.value.phase == TimerPhase.RESTING) {
                        finishRestWithNotice()
                    }
                }
            }
        } else {
            _state.update {
                if (restUntilEpoch == until && it.phase == TimerPhase.RESTING) {
                    it.copy(restRemainingMillis = remaining)
                } else {
                    it
                }
            }
        }
    }

    /**
     * 休息结束：自动开始下一轮专注（第二次改进 P10）。
     * 由计时控制层触发，不依赖专注页面是否可见；同一时间只会有一处触发。
     */
    private suspend fun finishRestWithNotice() {
        endRest()
        cancelAlarm()
        cancelProgressNotification()
        startLocked(continueLoop = true)
    }

    private suspend fun endRest() {
        restUntilEpoch = null
        checkpointDao.load()?.let { checkpoint ->
            checkpointDao.save(
                checkpoint.copy(
                    restStartedAtEpochMillis = null,
                    restUntilEpochMillis = null,
                    updatedAtEpochMillis = wall.now().toEpochMilli(),
                )
            )
        }
    }

    // ---- 系统资源 ----

    private fun updateProgressNotification() {
        if (systemIntegration) TimerNotifications.showProgress(appContext, _state.value)
    }

    // ---- 系统集成（测试时可整体关闭）----

    private fun startService() {
        if (systemIntegration) TimerService.start(appContext)
    }

    private fun stopService() {
        if (systemIntegration) TimerService.stop(appContext)
    }

    private fun scheduleAlarm(triggerAtMillis: Long) {
        if (systemIntegration) TimerAlarm.schedule(appContext, triggerAtMillis)
    }

    private fun cancelAlarm() {
        if (systemIntegration) TimerAlarm.cancel(appContext)
    }

    private fun cancelProgressNotification() {
        if (systemIntegration) TimerNotifications.cancelProgress(appContext)
    }

    private fun notifyDone(title: String, text: String) {
        if (systemIntegration) TimerNotifications.showDone(appContext, title, text)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = appContext.getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            runCatching { acquire(MAX_WAKE_LOCK_MILLIS) }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    // ---- 工具 ----

    private fun epochDayOf(epochMillis: Long): Long =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    private fun defaultPlanned(state: FocusTimerState): Long =
        if (state.plannedMillis > 0) state.plannedMillis else FocusTimerState.DEFAULT_POMODORO_MINUTES * 60_000L

    private fun doneTitle(taskTitle: String?, reason: String): String = when {
        reason == FocusEndReason.TARGET_REACHED -> "番茄完成"
        taskTitle != null -> "专注结束 · $taskTitle"
        else -> "专注结束"
    }

    private fun doneText(effectiveMillis: Long, counted: Boolean): String {
        val minutes = effectiveMillis / 60_000
        val seconds = (effectiveMillis % 60_000) / 1000
        val duration = if (minutes > 0) "${minutes} 分 ${seconds} 秒" else "${seconds} 秒"
        return if (counted) "$duration，已计入专注统计" else "$duration，未计入统计（需关联任务且满 5 秒）"
    }

    companion object {
        private const val TICK_INTERVAL_MILLIS = 200L
        private const val HEARTBEAT_INTERVAL_MILLIS = 30_000L
        private const val WAKE_LOCK_TAG = "timestation:focus"
        private const val MAX_WAKE_LOCK_MILLIS = 6 * 60 * 60 * 1000L
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 180
        const val MIN_REST_MINUTES = 1
        const val MAX_REST_MINUTES = 30
    }
}
