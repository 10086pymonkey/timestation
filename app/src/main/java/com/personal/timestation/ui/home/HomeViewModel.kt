package com.personal.timestation.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.timestation.data.local.TagEntity
import com.personal.timestation.data.repository.CheckInRepository
import com.personal.timestation.data.repository.EditScope
import com.personal.timestation.data.repository.EditorExtras
import com.personal.timestation.data.repository.ListOrderRepository
import com.personal.timestation.data.repository.TaskDraft
import com.personal.timestation.data.repository.TaskRepository
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.taskeditor.EditorSeed
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 打开中的任务编辑器。editing 为空表示新建。 */
data class EditorUi(
    val editing: TaskCard?,
    val seed: EditorSeed,
    val tags: List<TagEntity>,
    /** 重复任务在保存/删除时需要问"只这一次还是以后都改"（PRD 6.3）。 */
    val isRecurring: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: TaskRepository,
    private val checkInRepository: CheckInRepository? = null,
    private val listOrderRepository: ListOrderRepository? = null,
    /** 任务变动后重建重复实例与提醒，保持库与系统闹钟一致。 */
    private val sync: suspend () -> Unit = {},
) : ViewModel() {

    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate

    val tasks: StateFlow<List<TaskCard>> = _selectedDate
        .flatMapLatest { repository.observeDay(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val todos: StateFlow<List<TaskCard>> = repository.observeTodos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tags: StateFlow<List<TagEntity>> = repository.observeTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val savedPositions = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val pendingOrders = linkedMapOf<Long, Map<String, Int>>()
    private var orderSequence = 0L
    private val orderWrites = Mutex()
    private val _listPositions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val listPositions = _listPositions.asStateFlow()

    init {
        listOrderRepository?.let { repository ->
            viewModelScope.launch {
                repository.observePositions().collect {
                    savedPositions.value = it
                    publishPositions()
                }
            }
        }
    }

    private fun publishPositions() {
        _listPositions.value = buildMap {
            putAll(savedPositions.value)
            pendingOrders.values.forEach { putAll(it) }
        }
    }

    private val _editors = MutableStateFlow<List<EditorUi>>(emptyList())
    val editors: StateFlow<List<EditorUi>> = _editors.asStateFlow()

    /** 补勾时要问的时间目标：非计时任务在过去日期勾选完成。 */
    private val _backfillTarget = MutableStateFlow<TaskCard?>(null)
    val backfillTarget: StateFlow<TaskCard?> = _backfillTarget.asStateFlow()

    /** 每张周页记住自己的选中日：首次进入新周选周一（今天在本周则选今天）。 */
    private val weekMemory = mutableMapOf<Long, LocalDate>()

    fun selectDate(date: LocalDate) {
        _selectedDate.value = date
        weekMemory[weekStartOf(date).toEpochDay()] = date
    }

    /** 点击箭头换周：按同一套"新周选周一/返回记忆"规则取选中日。 */
    fun shiftWeek(weeks: Long) {
        selectWeek(weekStartOf(_selectedDate.value).plusWeeks(weeks))
    }

    /** 滑动换周：delta 为相对当前周的方向（+1 下一周，-1 上一周）。 */
    fun swipeWeek(delta: Int) {
        if (delta == 0) return
        selectWeek(weekStartOf(_selectedDate.value).plusWeeks(delta.toLong()))
    }

    private fun selectWeek(weekStart: LocalDate) {
        val remembered = weekMemory[weekStart.toEpochDay()]
        val today = LocalDate.now()
        val target = remembered
            ?: if (today >= weekStart && today <= weekStart.plusDays(6)) today else weekStart
        _selectedDate.value = target
        weekMemory[weekStart.toEpochDay()] = target
    }

    fun openCreate() {
        if (_selectedDate.value.isBefore(LocalDate.now())) return
        _editors.value = listOf(
            EditorUi(
                editing = null,
                seed = EditorSeed(date = _selectedDate.value, isTodo = false),
                tags = tags.value,
            )
        )
    }

    fun openEdit(card: TaskCard) = openEdit(card, fromInbox = false)

    fun openInboxTask(card: TaskCard) = openEdit(card, fromInbox = true)

    private fun openEdit(card: TaskCard, fromInbox: Boolean) {
        val currentEditors = _editors.value
        viewModelScope.launch {
            val extras: EditorExtras = repository.editorExtras(card.taskId)
            if (_editors.value !== currentEditors) return@launch
            val editor = EditorUi(
                editing = card,
                seed = EditorSeed(
                    taskId = card.taskId,
                    occurrenceId = card.occurrenceId,
                    title = card.title,
                    description = card.description.orEmpty(),
                    date = card.scheduledEpochDay?.let { LocalDate.ofEpochDay(it) } ?: _selectedDate.value,
                    isTodo = card.isTodo,
                    colorArgb = card.colorArgb,
                    tagId = card.tagId,
                    timerMode = card.timerMode,
                    timerMinutes = card.timerTargetMinutes,
                    repeat = extras.repeat,
                    planEnd = extras.planEndEpochDay?.let { LocalDate.ofEpochDay(it) },
                    reminderMinute = extras.reminderMinuteOfDay,
                ),
                tags = tags.value,
                isRecurring = extras.isRecurring,
            )
            _editors.value = if (fromInbox) currentEditors + editor else listOf(editor)
        }
    }

    fun closeEditor() {
        _editors.value = _editors.value.dropLast(1)
    }

    fun saveEditor(draft: TaskDraft, scope: EditScope = EditScope.THIS_AND_FUTURE) {
        val current = _editors.value.lastOrNull() ?: return
        viewModelScope.launch {
            val editing = current.editing
            if (editing == null) {
                repository.createTask(draft)
            } else {
                repository.updateTask(editing.taskId, editing.occurrenceId, draft, scope)
            }
            if (_editors.value.lastOrNull() === current) closeEditor()
            sync()
        }
    }

    /** 删除：重复任务按作用范围处理，非重复任务整条墓碑。 */
    fun deleteEditedTask(scope: EditScope = EditScope.THIS_AND_FUTURE) {
        val current = _editors.value.lastOrNull() ?: return
        val editing = current.editing ?: return
        viewModelScope.launch {
            if (current.isRecurring) {
                repository.deleteOccurrence(editing.taskId, editing.occurrenceId, scope)
            } else {
                repository.deleteTask(editing.taskId)
            }
            if (_editors.value.lastOrNull() === current) closeEditor()
            sync()
        }
    }

    fun deleteInboxTask(card: TaskCard) {
        viewModelScope.launch {
            if (repository.editorExtras(card.taskId).isRecurring) {
                repository.deleteOccurrence(card.taskId, card.occurrenceId, EditScope.THIS_ONLY)
            } else {
                repository.deleteTask(card.taskId)
            }
            sync()
        }
    }

    fun createTag(name: String) {
        viewModelScope.launch { repository.createTag(name) }
    }

    fun renameTag(tagId: String, name: String) {
        viewModelScope.launch { repository.renameTag(tagId, name) }
    }

    fun deleteTag(tagId: String) {
        viewModelScope.launch { repository.deleteTag(tagId) }
    }

    fun toggleComplete(card: TaskCard) {
        viewModelScope.launch {
            if (card.completed) {
                repository.uncomplete(card.occurrenceId)
                sync()
            } else {
                val isPast = card.scheduledEpochDay?.let { it < LocalDate.now().toEpochDay() } == true
                if (isPast && !card.hasTimer) {
                    _backfillTarget.value = card
                } else {
                    repository.complete(card)
                    sync()
                }
            }
        }
    }

    /** 补勾确认：使用用户选择的时间作为原完成时刻。 */
    fun confirmBackfill(minuteOfDay: Int?) {
        val card = _backfillTarget.value ?: return
        _backfillTarget.value = null
        viewModelScope.launch {
            val day = card.scheduledEpochDay ?: LocalDate.now().toEpochDay()
            val atMillis = if (minuteOfDay == null) {
                System.currentTimeMillis()
            } else {
                LocalDate.ofEpochDay(day)
                    .atStartOfDay(java.time.ZoneId.systemDefault())
                    .plusMinutes(minuteOfDay.toLong())
                    .toInstant()
                    .toEpochMilli()
            }
            repository.complete(card, atMillis)
            sync()
        }
    }

    fun cancelBackfill() {
        _backfillTarget.value = null
    }

    /** 保存拖动后的任务顺序。 */
    fun reorderEntries(orderedKeys: List<String>) {
        val repo = listOrderRepository ?: return
        val request = ++orderSequence
        val positions = orderedKeys.withIndex().associate { (index, id) -> id to index }
        pendingOrders[request] = positions
        publishPositions()
        viewModelScope.launch {
            orderWrites.withLock {
                try {
                    repo.applyOrder(orderedKeys)
                    savedPositions.value += positions
                } finally {
                    pendingOrders.remove(request)
                    publishPositions()
                }
            }
        }
    }

    // ---------------------------------------------------------------- 打卡

    fun checkIn(type: String) {
        val repo = checkInRepository ?: return
        viewModelScope.launch { repo.checkIn(type) }
    }

    class Factory(
        private val repository: TaskRepository,
        private val checkInRepository: CheckInRepository? = null,
        private val listOrderRepository: ListOrderRepository? = null,
        private val sync: suspend () -> Unit = {},
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return HomeViewModel(
                repository,
                checkInRepository,
                listOrderRepository,
                sync,
            ) as T
        }
    }
}

/** 周一开始的周起始日。 */
internal fun weekStartOf(date: LocalDate): LocalDate =
    date.minusDays((date.dayOfWeek.value - 1).toLong())

/** 两个日期相差多少周（以周一为准），用于横向分页定位。 */
internal fun weeksBetween(fromWeekStart: LocalDate, toWeekStart: LocalDate): Int =
    ChronoUnit.WEEKS.between(fromWeekStart, toWeekStart).toInt()

internal fun currentWeekStart(): LocalDate =
    LocalDate.now().with(DayOfWeek.MONDAY)
