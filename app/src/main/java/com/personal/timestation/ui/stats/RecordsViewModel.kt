package com.personal.timestation.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.timestation.core.stats.EventGroup
import com.personal.timestation.core.stats.EventSort
import com.personal.timestation.core.stats.EventTable
import com.personal.timestation.core.stats.StatisticsRange
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import com.personal.timestation.core.stats.NormalizedDistribution
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.SettingsRepository
import com.personal.timestation.data.repository.StatsRepository
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecordsUiState(
    /** 热力图使用的月份（保持原行为，不在本次改进范围）。 */
    val month: YearMonth = YearMonth.now(),
    /** 月度专注时段分布自己的月份（第二次改进 P13：与统计月解耦）。 */
    val distMonth: YearMonth = YearMonth.now(),
    /** 月度专注统计自己的月份。 */
    val statsMonth: YearMonth = YearMonth.now(),
    val year: Int = YearMonth.now().year,
    val chartsReady: Boolean = false,
    /** 热力图月份的 18 组分布。 */
    val monthBuckets: LongArray = LongArray(18),
    /** 时段分布月的 18 组分布与归一化分母天数。 */
    val distBuckets: LongArray = LongArray(18),
    val distDays: Int = 0,
    /** 统计月的每日时长，横轴标签是日期数字。 */
    val monthDaily: List<LinePoint> = emptyList(),
    /** 每年 12 个月的总时长。 */
    val yearMonthly: List<LinePoint> = emptyList(),
    val eventRows: List<com.personal.timestation.data.repository.EventStatRow> = emptyList(),
    val eventRange: StatisticsRange = StatisticsRange.Default,
    val eventSort: EventSort = EventSort.Default,
    val eventGroups: List<EventGroup> = emptyList(),
    val monthHeat: Map<Long, Long> = emptyMap(),
    val yearHeat: Map<Long, Long> = emptyMap(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RecordsUiState) return false
        return month == other.month &&
            distMonth == other.distMonth &&
            statsMonth == other.statsMonth &&
            year == other.year &&
            chartsReady == other.chartsReady &&
            monthBuckets.contentEquals(other.monthBuckets) &&
            distBuckets.contentEquals(other.distBuckets) &&
            distDays == other.distDays &&
            monthDaily == other.monthDaily &&
            yearMonthly == other.yearMonthly &&
            eventRows == other.eventRows &&
            eventRange == other.eventRange &&
            eventSort == other.eventSort &&
            eventGroups == other.eventGroups &&
            monthHeat == other.monthHeat &&
            yearHeat == other.yearHeat
    }

    override fun hashCode(): Int {
        var result = month.hashCode()
        result = 31 * result + distMonth.hashCode()
        result = 31 * result + statsMonth.hashCode()
        result = 31 * result + year
        result = 31 * result + chartsReady.hashCode()
        result = 31 * result + monthBuckets.contentHashCode()
        result = 31 * result + distBuckets.contentHashCode()
        result = 31 * result + distDays
        result = 31 * result + monthDaily.hashCode()
        result = 31 * result + yearMonthly.hashCode()
        result = 31 * result + eventRows.hashCode()
        result = 31 * result + eventRange.hashCode()
        result = 31 * result + eventSort.hashCode()
        result = 31 * result + eventGroups.hashCode()
        result = 31 * result + monthHeat.hashCode()
        result = 31 * result + yearHeat.hashCode()
        return result
    }
}

/**
 * 更多记录的数据。三张图与热力图全部来自统一引擎，同一次刷新保证跨页总时长一致（M6-09）。
 */
class RecordsViewModel(
    private val focusRepository: FocusRepository,
    private val statsRepository: StatsRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RecordsUiState())
    val state: StateFlow<RecordsUiState> = _state.asStateFlow()

    private var eventJob: Job? = null
    private var chartsJob: Job? = null
    private var eventSortRevision = 0L

    init {
        refreshEvents()
        refreshAll()
    }

    /** 复盘可提前加载默认周期，再由更多记录复用这一份数据。 */
    fun prepareForOpen() {
        val currentMonth = YearMonth.now()
        val current = _state.value
        val samePeriods = current.month == currentMonth && current.distMonth == currentMonth &&
            current.statsMonth == currentMonth && current.year == currentMonth.year
        if (samePeriods && chartsJob?.isActive == true) {
            return
        }
        _state.update {
            it.copy(
                month = currentMonth,
                distMonth = currentMonth,
                statsMonth = currentMonth,
                year = currentMonth.year,
                chartsReady = false,
            )
        }
        refreshAll()
    }

    private fun refreshAll() {
        chartsJob?.cancel()
        chartsJob = viewModelScope.launch {
            val current = _state.value
            val todayEpochDay = LocalDate.now().toEpochDay()
            val monthlyStats = listOf(current.month, current.distMonth, current.statsMonth).distinct()
                .associateWith { month -> focusRepository.statistics(month.atDay(1), month.atEndOfMonth()) }
            val monthStats = monthlyStats.getValue(current.month)
            val distStats = monthlyStats.getValue(current.distMonth)
            val statsMonthStats = monthlyStats.getValue(current.statsMonth)
            val yearStats = focusRepository.statistics(LocalDate.of(current.year, 1, 1), LocalDate.of(current.year, 12, 31))

            val monthDaily = statsMonthStats.perDay.map { LinePoint("${LocalDate.ofEpochDay(it.epochDay).dayOfMonth}", it.millis) }
            val byMonth = yearStats.perDay.groupBy { LocalDate.ofEpochDay(it.epochDay).monthValue }
            val yearMonthly = (1..12).map { month ->
                LinePoint("${month}月", byMonth[month]?.sumOf { it.millis } ?: 0L)
            }
            val distDays = NormalizedDistribution.countedDays(
                current.distMonth.atDay(1).toEpochDay(),
                current.distMonth.atEndOfMonth().toEpochDay(),
                todayEpochDay,
            )

            _state.update {
                it.copy(
                    chartsReady = true,
                    monthBuckets = monthStats.hourlyBuckets,
                    distBuckets = distStats.hourlyBuckets,
                    distDays = distDays,
                    monthDaily = monthDaily,
                    yearMonthly = yearMonthly,
                    monthHeat = monthStats.perDay.filter { d -> d.millis > 0 }.associate { d -> d.epochDay to d.millis },
                    yearHeat = yearStats.perDay.filter { d -> d.millis > 0 }.associate { d -> d.epochDay to d.millis },
                )
            }
        }
    }

    fun previousMonth() {
        _state.update { it.copy(month = it.month.minusMonths(1)) }
        refreshAll()
    }

    fun nextMonth() {
        _state.update { it.copy(month = it.month.plusMonths(1)) }
        refreshAll()
    }

    /** 时段分布图自己的月份切换，不影响月度统计（P13）。 */
    fun previousDistMonth() {
        _state.update { it.copy(distMonth = it.distMonth.minusMonths(1)) }
        refreshAll()
    }

    fun nextDistMonth() {
        _state.update { it.copy(distMonth = it.distMonth.plusMonths(1)) }
        refreshAll()
    }

    /** 月度统计自己的月份切换，不影响时段分布（P13）。 */
    fun previousStatsMonth() {
        _state.update { it.copy(statsMonth = it.statsMonth.minusMonths(1)) }
        refreshAll()
    }

    fun nextStatsMonth() {
        _state.update { it.copy(statsMonth = it.statsMonth.plusMonths(1)) }
        refreshAll()
    }

    fun previousYear() {
        _state.update { it.copy(year = it.year - 1) }
        refreshAll()
    }

    fun nextYear() {
        _state.update { it.copy(year = it.year + 1) }
        refreshAll()
    }

    fun setEventRange(range: StatisticsRange) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { settingsRepository.setEventRange(range) }
        }
        refreshEvents()
    }

    fun refreshEvents() {
        eventJob?.cancel()
        val sortRevision = eventSortRevision
        eventJob = viewModelScope.launch {
            val savedSort = settingsRepository.eventSort()
            if (sortRevision == eventSortRevision) applyEventSort(savedSort)
            val range = settingsRepository.eventRange()
            val rows = statsRepository.eventRows(range)
            val items = rows.map { it.item }
            _state.update {
                it.copy(eventRange = range, eventRows = rows, eventGroups = EventTable.build(items, it.eventSort))
            }
        }
    }

    fun setEventSort(sort: EventSort) {
        if (_state.value.eventSort == sort) return
        eventSortRevision++
        applyEventSort(sort)
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { settingsRepository.setEventSort(sort) }
        }
    }

    private fun applyEventSort(sort: EventSort) {
        _state.update {
            if (it.eventSort == sort) it
            else it.copy(eventSort = sort, eventGroups = EventTable.build(it.eventRows.map { row -> row.item }, sort))
        }
    }

    class Factory(
        private val focusRepository: FocusRepository,
        private val statsRepository: StatsRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RecordsViewModel(focusRepository, statsRepository, settingsRepository) as T
    }
}
