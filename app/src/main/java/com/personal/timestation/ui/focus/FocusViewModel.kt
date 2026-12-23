package com.personal.timestation.ui.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.timestation.data.local.TimerMode
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.SettingsRepository
import com.personal.timestation.timer.DurationPreset
import com.personal.timestation.timer.FocusTaskOption
import com.personal.timestation.timer.FocusTimerState
import com.personal.timestation.timer.TimerController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 专注页只做两件事：把用户操作交给 [TimerController]，把控制器状态渲染出来。
 * 计时数字与统计口径都不在这里计算（T37）。
 */
class FocusViewModel(
    private val controller: TimerController,
    private val focusRepository: FocusRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    val timer: StateFlow<FocusTimerState> = controller.state

    val tasks: StateFlow<List<FocusTaskOption>> = focusRepository.observeActiveTaskOptions()
        .onEach { options ->
            val selectedId = controller.state.value.taskId
            if (selectedId != null && options.none { it.taskId == selectedId }) {
                controller.clearUnavailableTask()
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _customMinutes = MutableStateFlow(SettingsRepository.DEFAULT_CUSTOM_MINUTES)
    val customMinutes: StateFlow<Int> = _customMinutes.asStateFlow()

    init {
        viewModelScope.launch {
            _customMinutes.value = settingsRepository.customMinutes()
        }
    }

    /**
     * 只关联任务，不改变用户已经选好的番茄/正计时与时长。
     * 任务自带的计时配置在首页卡片的计时入口生效（那里是"按任务配置启动"），
     * 专注页上用户可见的模式选择优先，避免选个任务就把页面切走。
     */
    fun selectTask(option: FocusTaskOption?) {
        viewModelScope.launch { controller.attachTask(option) }
    }

    fun setMode(mode: String) = controller.setMode(mode)

    fun start() {
        viewModelScope.launch { controller.start() }
    }

    fun pause() {
        viewModelScope.launch { controller.pause() }
    }

    fun resume() {
        viewModelScope.launch { controller.resume() }
    }

    fun finish() {
        viewModelScope.launch { controller.finish() }
    }

    fun skipRest() {
        viewModelScope.launch { controller.skipRest() }
    }

    fun reset() {
        viewModelScope.launch { controller.reset() }
    }

    fun saveMotto(text: String) {
        viewModelScope.launch { controller.persistMotto(text) }
    }

    fun saveCustomMinutes(minutes: Int) {
        val value = minutes.coerceIn(TimerController.MIN_MINUTES, TimerController.MAX_MINUTES)
        viewModelScope.launch {
            settingsRepository.setCustomMinutes(value)
            _customMinutes.value = value
            if (!controller.state.value.isInProgress) {
                controller.setPomodoroMinutes(value, DurationPreset.CUSTOM)
            }
        }
    }

    class Factory(
        private val controller: TimerController,
        private val focusRepository: FocusRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return FocusViewModel(controller, focusRepository, settingsRepository) as T
        }
    }
}
