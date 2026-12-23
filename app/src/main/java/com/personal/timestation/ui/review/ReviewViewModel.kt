package com.personal.timestation.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.timestation.core.stats.NormalizedDistribution
import com.personal.timestation.core.stats.StatisticsRange
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.SettingsRepository
import com.personal.timestation.data.repository.StatsRepository
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 占比卡片的统计范围。自定义不显示周期切换箭头（PRD 第 10 节）。 */
enum class PieRange(val label: String) {
    DAY("日"), WEEK("周"), MONTH("月"), CUSTOM("自定义"),
}

private val pieDayFormatter = DateTimeFormatter.ofPattern("M月d日")

private fun formatPieDay(date: LocalDate): String = date.format(pieDayFormatter)

data class PieEntry(
    val taskId: String,
    val title: String,
    val millis: Long,
    val colorArgb: Int?,
)

data class ReviewUiState(
    val cumulativeCount: Int = 0,
    val cumulativeMillis: Long = 0L,
    val averageMillis: Long = 0L,
    val hasHistory: Boolean = false,
    val rangeStart: LocalDate? = null,
    val rangeEnd: LocalDate? = null,
    // 今日/选定日
    val selectedDate: LocalDate = LocalDate.now(),
    val selectedCount: Int = 0,
    val selectedMillis: Long = 0L,
    // 占比：独立的周期锚点，切换/箭头不影响其他统计卡片（第二次改进 P11）
    val pieRange: PieRange = PieRange.DAY,
    val pieAnchor: LocalDate = LocalDate.now(),
    val pieEntries: List<PieEntry> = emptyList(),
    val pieTagEntries: List<PieEntry> = emptyList(),
    val pieByTag: Boolean = false,
    val pieTotalMillis: Long = 0L,
    /** 饼图实际查询范围的展示文字：日显示具体日期，周显示周一至周日等。 */
    val pieRangeText: String = "",
    val customStart: LocalDate = LocalDate.now().minusDays(6),
    val customEnd: LocalDate = LocalDate.now(),
    // 本周时段分布
    val weekStart: LocalDate = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
    val weekBuckets: LongArray = LongArray(18),
    /** 本周纳入归一化分母的自然日数（周一计至今天）。 */
    val weekDays: Int = 0,
    /** 用户通过右上角日历入口改过累计范围。 */
    val cumulativeRange: StatisticsRange = StatisticsRange.Default,
) {
    val weekEnd: LocalDate get() = weekStart.plusDays(6)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReviewUiState) return false
        return cumulativeCount == other.cumulativeCount &&
            cumulativeMillis == other.cumulativeMillis &&
            averageMillis == other.averageMillis &&
            hasHistory == other.hasHistory &&
            rangeStart == other.rangeStart &&
            rangeEnd == other.rangeEnd &&
            selectedDate == other.selectedDate &&
            selectedCount == other.selectedCount &&
            selectedMillis == other.selectedMillis &&
            pieRange == other.pieRange &&
            pieAnchor == other.pieAnchor &&
            pieEntries == other.pieEntries &&
            pieTagEntries == other.pieTagEntries &&
            pieByTag == other.pieByTag &&
            pieTotalMillis == other.pieTotalMillis &&
            pieRangeText == other.pieRangeText &&
            customStart == other.customStart &&
            customEnd == other.customEnd &&
            weekStart == other.weekStart &&
            weekBuckets.contentEquals(other.weekBuckets) &&
            weekDays == other.weekDays &&
            cumulativeRange == other.cumulativeRange
    }

    override fun hashCode(): Int {
        var result = cumulativeCount
        result = 31 * result + cumulativeMillis.hashCode()
        result = 31 * result + averageMillis.hashCode()
        result = 31 * result + hasHistory.hashCode()
        result = 31 * result + (rangeStart?.hashCode() ?: 0)
        result = 31 * result + (rangeEnd?.hashCode() ?: 0)
        result = 31 * result + selectedDate.hashCode()
        result = 31 * result + selectedCount
        result = 31 * result + selectedMillis.hashCode()
        result = 31 * result + pieRange.hashCode()
        result = 31 * result + pieAnchor.hashCode()
        result = 31 * result + pieEntries.hashCode()
        result = 31 * result + pieTagEntries.hashCode()
        result = 31 * result + pieByTag.hashCode()
        result = 31 * result + pieTotalMillis.hashCode()
        result = 31 * result + pieRangeText.hashCode()
        result = 31 * result + customStart.hashCode()
        result = 31 * result + customEnd.hashCode()
        result = 31 * result + weekStart.hashCode()
        result = 31 * result + weekBuckets.contentHashCode()
        result = 31 * result + weekDays
        result = 31 * result + cumulativeRange.hashCode()
        return result
    }
}

/**
 * 复盘首页。所有数字来自统一引擎；页面只做范围选择与展示。
 */
class ReviewViewModel(
    private val focusRepository: FocusRepository,
    private val statsRepository: StatsRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ReviewUiState())
    private var cumulativeJob: Job? = null
    private var pieJob: Job? = null
    private var weekJob: Job? = null
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    init {
        refreshAll()
    }

    fun setCumulativeRange(range: StatisticsRange) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // 一经确认，即使立即离开页面，也写完这次选择。
            withContext(NonCancellable) { settingsRepository.setReviewRange(range) }
        }
        refreshCumulative()
    }

    fun refreshAll() {
        refreshCumulative()
        refreshSelectedDay()
        refreshPie()
        refreshWeek()
    }

    private fun refreshCumulative() {
        cumulativeJob?.cancel()
        cumulativeJob = viewModelScope.launch {
            val today = LocalDate.now()
            val range = settingsRepository.reviewRange()
            val first = if (range == StatisticsRange.Default) focusRepository.firstValidDate() else null
            val dates = range.resolve(today, first)
            val rangeFrom = dates?.start
            val rangeTo = dates?.endInclusive
            var cumulativeCount = 0
            var cumulativeMillis = 0L
            var average = 0L
            if (rangeFrom != null && rangeTo != null) {
                val cumulative = focusRepository.statistics(rangeFrom, rangeTo)
                val days = java.time.temporal.ChronoUnit.DAYS.between(rangeFrom, rangeTo).toInt() + 1
                cumulativeCount = cumulative.sessionCount
                cumulativeMillis = cumulative.totalMillis
                average = if (days > 0) cumulativeMillis / days else 0L
            }

            _state.update {
                it.copy(
                    cumulativeCount = cumulativeCount,
                    cumulativeMillis = cumulativeMillis,
                    averageMillis = average,
                    hasHistory = rangeFrom != null,
                    rangeStart = rangeFrom,
                    rangeEnd = rangeTo,
                    cumulativeRange = range,
                )
            }
        }
    }

    fun selectDate(date: LocalDate) {
        _state.update { it.copy(selectedDate = date) }
        refreshSelectedDay()
    }

    fun previousDay() = selectDate(_state.value.selectedDate.minusDays(1))

    fun nextDay() = selectDate(_state.value.selectedDate.plusDays(1))

    fun setPieRange(range: PieRange) {
        _state.update { it.copy(pieRange = range) }
        refreshPie()
    }

    fun setPieByTag(byTag: Boolean) {
        _state.update { it.copy(pieByTag = byTag) }
    }

    /** 饼图周期导航：日/周/月切换相邻周期，使用独立的锚点状态（P11）。 */
    fun piePrevious() = shiftPieAnchor(-1)

    fun pieNext() = shiftPieAnchor(1)

    private fun shiftPieAnchor(direction: Int) {
        val current = _state.value
        val anchor = when (current.pieRange) {
            PieRange.DAY -> current.pieAnchor.plusDays(direction.toLong())
            PieRange.WEEK -> current.pieAnchor.plusWeeks(direction.toLong())
            PieRange.MONTH -> current.pieAnchor.plusMonths(direction.toLong())
            PieRange.CUSTOM -> return
        }
        _state.update { it.copy(pieAnchor = anchor) }
        refreshPie()
    }

    fun setCustomRange(start: LocalDate, end: LocalDate) {
        val (from, to) = if (start.isAfter(end)) end to start else start to end
        _state.update {
            it.copy(
                customStart = from,
                customEnd = to,
                pieRange = PieRange.CUSTOM,
            )
        }
        refreshPie()
    }

    fun previousWeek() {
        _state.update { it.copy(weekStart = it.weekStart.minusWeeks(1)) }
        refreshWeek()
    }

    fun nextWeek() {
        _state.update { it.copy(weekStart = it.weekStart.plusWeeks(1)) }
        refreshWeek()
    }

    fun thisWeek() {
        _state.update {
            it.copy(weekStart = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
        }
        refreshWeek()
    }

    private fun refreshSelectedDay() {
        viewModelScope.launch {
            val date = _state.value.selectedDate
            val stats = focusRepository.statistics(date, date)
            _state.update {
                it.copy(selectedCount = stats.sessionCount, selectedMillis = stats.totalMillis)
            }
        }
    }

    /** 饼图实际查询范围：日=具体日期，周=周一至周日，月=月初至月末，自定义=选定起止（P11）。 */
    private fun pieRangeOf(state: ReviewUiState): Triple<LocalDate, LocalDate, String> = when (val range = state.pieRange) {
        PieRange.DAY -> Triple(state.pieAnchor, state.pieAnchor, formatPieDay(state.pieAnchor))
        PieRange.WEEK -> {
            val start = state.pieAnchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val end = start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            Triple(start, end, "${formatPieDay(start)}—${formatPieDay(end)}")
        }
        PieRange.MONTH -> {
            val month = YearMonth.from(state.pieAnchor)
            Triple(month.atDay(1), month.atEndOfMonth(), "${month.year}年${month.monthValue}月")
        }
        PieRange.CUSTOM -> Triple(
            state.customStart,
            state.customEnd,
            "${state.customStart.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))}" +
                "—${state.customEnd.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))}",
        )
    }

    private fun refreshPie() {
        pieJob?.cancel()
        pieJob = viewModelScope.launch {
            val current = _state.value
            val (from, to, rangeText) = pieRangeOf(current)
            val stats = focusRepository.statistics(from, to)
            val colors = statsRepository.taskVersions()
                .mapNotNull { v -> v.taskId to v.colorArgb }
                .toMap()
            val entries = stats.perTask
                .filter { it.totalMillis > 0 }
                .sortedByDescending { it.totalMillis }
                .map { PieEntry(it.taskId, it.title, it.totalMillis, colors[it.taskId]) }
            val tagNames = statsRepository.tagNames()
            val tags = stats.perTag
                .filter { it.totalMillis > 0 }
                .groupBy { it.tagId?.takeIf(tagNames::containsKey) }
                .map { (id, group) ->
                    PieEntry(id.orEmpty(), tagNames[id] ?: "未分类", group.sumOf { it.totalMillis }, null)
                }
                .sortedWith(compareByDescending<PieEntry> { it.millis }.thenBy { it.title })
            _state.update {
                it.copy(
                    pieEntries = entries,
                    pieTagEntries = tags,
                    pieTotalMillis = stats.totalMillis,
                    pieRangeText = rangeText,
                )
            }
        }
    }

    private fun refreshWeek() {
        weekJob?.cancel()
        weekJob = viewModelScope.launch {
            val start = _state.value.weekStart
            val end = start.plusDays(6)
            val stats = focusRepository.statistics(start, end)
            val days = NormalizedDistribution.countedDays(
                start.toEpochDay(), end.toEpochDay(), LocalDate.now().toEpochDay(),
            )
            _state.update { it.copy(weekBuckets = stats.hourlyBuckets, weekDays = days) }
        }
    }

    class Factory(
        private val focusRepository: FocusRepository,
        private val statsRepository: StatsRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            @Suppress("UNCHECKED_CAST")
            return ReviewViewModel(focusRepository, statsRepository, settingsRepository) as T
        }
    }
}
