package com.personal.timestation.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.timestation.core.focus.TimelineSlice
import com.personal.timestation.data.holiday.HolidayRepository
import com.personal.timestation.data.recurrence.WorkdayCalendar
import com.personal.timestation.data.local.CheckInEntity
import com.personal.timestation.data.repository.CheckInRepository
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.TaskRepository
import com.personal.timestation.model.TaskCard
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/** 月历上的节假日标记；普通日子不进这个表。 */
data class HolidayMark(
    val name: String?,
    val isWorkday: Boolean,
)

data class HolidayMonth(
    val marks: Map<Long, HolidayMark> = emptyMap(),
    /** 该年放假安排是否已获取；false 时界面要提示"只按周末判断"。 */
    val covered: Boolean = true,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(
    private val repository: TaskRepository,
    private val holidayRepository: HolidayRepository? = null,
    private val focusRepository: FocusRepository? = null,
    private val checkInRepository: CheckInRepository? = null,
) : ViewModel() {

    private val _month = MutableStateFlow(YearMonth.now())
    val month: StateFlow<YearMonth> = _month

    /** 一周纵览的周一。与月视图各自维护，互不影响。 */
    private val _weekStart = MutableStateFlow(mondayOf(LocalDate.now()))
    val weekStart: StateFlow<LocalDate> = _weekStart

    /** 当月全部实例，按安排日期分组由界面完成。 */
    val monthTasks: StateFlow<List<TaskCard>> = _month
        .flatMapLatest { ym ->
            repository.observeRange(ym.atDay(1), ym.atEndOfMonth())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 一周内的实例，用于月视图之外的非计时完成标记（T48）。 */
    val weekTasks: StateFlow<List<TaskCard>> = _weekStart
        .flatMapLatest { start -> repository.observeRange(start, start.plusDays(6)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 一周的实际执行记录。会话表一有写入就重算，避免"刚记完却看不到"。
     * 数据全部来自片段，运行中的计时没有片段，因此不会出现在时间轴上（D11a）。
     */
    val weekTimeline: StateFlow<List<TimelineSlice>> = run {
        val focus = focusRepository
        if (focus == null) {
            MutableStateFlow(emptyList<TimelineSlice>())
        } else {
            combine(_weekStart, focus.observeSessionCount()) { start, _ -> start }
                .flatMapLatest { start ->
                    flow { emit(focus.weekTimeline(start, start.plusDays(6))) }
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        }
    }

    /** 一周内的打卡（早起/睡觉），与专注记录分开，只按实际时刻标记。 */
    val weekCheckIns: StateFlow<List<CheckInEntity>> = run {
        val repo = checkInRepository
        if (repo == null) {
            MutableStateFlow(emptyList<CheckInEntity>())
        } else {
            _weekStart
                .flatMapLatest { start -> repo.observeRange(start, start.plusDays(6)) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
        }
    }

    /**
     * 月历节假日与补班。与重复生成读同一份 WorkdayCalendar，避免两处判断不一致（AC-30）。
     */
    val holidays: StateFlow<HolidayMonth> = _month
        .flatMapLatest { ym ->
            flow {
                val repo = holidayRepository
                if (repo == null) {
                    emit(HolidayMonth())
                    return@flow
                }
                val calendar = repo.calendar(ym.atDay(1).toEpochDay(), ym.atEndOfMonth().toEpochDay())
                emit(
                    HolidayMonth(
                        marks = collectMarks(ym, calendar),
                        covered = calendar.hasDataFor(ym.atDay(1).toEpochDay()),
                    )
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HolidayMonth())

    private fun collectMarks(month: YearMonth, calendar: WorkdayCalendar): Map<Long, HolidayMark> {
        val marks = mutableMapOf<Long, HolidayMark>()
        var date = month.atDay(1)
        while (!date.isAfter(month.atEndOfMonth())) {
            val epochDay = date.toEpochDay()
            when {
                calendar.isStatutoryHoliday(epochDay) ->
                    marks[epochDay] = HolidayMark(calendar.holidayName(epochDay), isWorkday = false)

                calendar.isMakeUpWorkday(epochDay) ->
                    marks[epochDay] = HolidayMark(calendar.holidayName(epochDay), isWorkday = true)
            }
            date = date.plusDays(1)
        }
        return marks
    }

    fun showMonth(ym: YearMonth) {
        _month.value = ym
    }

    fun previousMonth() = showMonth(_month.value.minusMonths(1))

    fun nextMonth() = showMonth(_month.value.plusMonths(1))

    fun goToday() = showMonth(YearMonth.from(LocalDate.now()))

    fun showWeek(start: LocalDate) {
        _weekStart.value = mondayOf(start)
    }

    fun previousWeek() = showWeek(_weekStart.value.minusWeeks(1))

    fun nextWeek() = showWeek(_weekStart.value.plusWeeks(1))

    fun goThisWeek() = showWeek(LocalDate.now())

    class Factory(
        private val repository: TaskRepository,
        private val holidayRepository: HolidayRepository? = null,
        private val focusRepository: FocusRepository? = null,
        private val checkInRepository: CheckInRepository? = null,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return CalendarViewModel(repository, holidayRepository, focusRepository, checkInRepository) as T
        }
    }

    private companion object {
        /** 一周从周一开始（PRD 8.3）。 */
        fun mondayOf(date: LocalDate): LocalDate =
            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
}
