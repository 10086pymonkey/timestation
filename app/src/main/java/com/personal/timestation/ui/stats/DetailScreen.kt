package com.personal.timestation.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.personal.timestation.core.stats.NormalizedDistribution
import com.personal.timestation.data.repository.FocusRepository
import com.personal.timestation.data.repository.StatsRepository
import com.personal.timestation.ui.components.AppCard
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.Palette
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class DetailUiState(
    val title: String = "",
    val tagChip: String? = null,
    val timed: Boolean = true,
    val days: Int = 0,
    val totalMillis: Long = 0L,
    val statsMonth: YearMonth = YearMonth.now(),
    val distMonth: YearMonth = YearMonth.now(),
    val distDays: Int = 0,
    val year: Int = YearMonth.now().year,
    val monthBuckets: LongArray = LongArray(18),
    val monthDaily: List<LinePoint> = emptyList(),
    val yearMonthly: List<LinePoint> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DetailUiState) return false
        return title == other.title && tagChip == other.tagChip && timed == other.timed &&
            days == other.days && totalMillis == other.totalMillis &&
            statsMonth == other.statsMonth && distMonth == other.distMonth &&
            distDays == other.distDays && year == other.year &&
            monthBuckets.contentEquals(other.monthBuckets) &&
            monthDaily == other.monthDaily && yearMonthly == other.yearMonthly
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + (tagChip?.hashCode() ?: 0)
        result = 31 * result + timed.hashCode()
        result = 31 * result + days
        result = 31 * result + totalMillis.hashCode()
        result = 31 * result + statsMonth.hashCode()
        result = 31 * result + distMonth.hashCode()
        result = 31 * result + distDays
        result = 31 * result + year
        result = 31 * result + monthBuckets.contentHashCode()
        result = 31 * result + monthDaily.hashCode()
        result = 31 * result + yearMonthly.hashCode()
        return result
    }
}

/**
 * 任务/标签详情。只统计该范围内的数据，绝不用全局数字充当详情（PRD 11.4）。
 */
class DetailViewModel(
    private val focusRepository: FocusRepository,
    private val statsRepository: StatsRepository,
    private val taskId: String?,
    private val tagId: String?,
) : ViewModel() {

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null

    init {
        refreshAll()
    }

    fun refreshAll() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val current = _state.value
            val monthStats = rangeStats(current.statsMonth.atDay(1), current.statsMonth.atEndOfMonth())
            val distStart = current.distMonth.atDay(1)
            val distEnd = current.distMonth.atEndOfMonth()
            val distStats = if (current.distMonth == current.statsMonth) monthStats else rangeStats(distStart, distEnd)
            val distDays = NormalizedDistribution.countedDays(
                distStart.toEpochDay(), distEnd.toEpochDay(), LocalDate.now().toEpochDay(),
            )
            val yearStats = rangeStats(LocalDate.of(current.year, 1, 1), LocalDate.of(current.year, 12, 31))
            val first = focusRepository.firstValidDate()
            val allStats = if (first == null) {
                com.personal.timestation.core.focus.FocusStatistics(
                    0L, 0, 0, 0L, LongArray(18), emptyList(), emptyList(), emptyList(),
                )
            } else {
                rangeStats(first, LocalDate.of(current.year, 12, 31))
            }

            val monthDaily = monthStats.perDay.map {
                LinePoint("${LocalDate.ofEpochDay(it.epochDay).dayOfMonth}", it.millis)
            }
            val byMonth = yearStats.perDay.groupBy { LocalDate.ofEpochDay(it.epochDay).monthValue }
            val yearMonthly = (1..12).map { month ->
                LinePoint("${month}月", byMonth[month]?.sumOf { it.millis } ?: 0L)
            }

            val versions = statsRepository.taskVersions()
            val tags = statsRepository.tagNames()
            val title: String
            val chip: String?
            var timed = true
            var days = allStats.activeDays
            if (taskId != null) {
                val version = versions.firstOrNull { it.taskId == taskId }
                title = version?.title ?: "已删除任务"
                chip = version?.tagId?.let { tags[it] }
                timed = version?.timerMode != com.personal.timestation.data.local.TimerMode.NONE
                if (!timed) days = statsRepository.completedDays(taskId)
            } else {
                title = tagId?.let { tags[it] } ?: "未分类"
                chip = null
            }

            _state.update {
                it.copy(
                    title = title,
                    tagChip = chip,
                    timed = timed,
                    days = days,
                    totalMillis = allStats.totalMillis,
                    monthBuckets = distStats.hourlyBuckets,
                    distDays = distDays,
                    monthDaily = monthDaily,
                    yearMonthly = yearMonthly,
                )
            }
        }
    }

    fun previousDistMonth() = shiftMonth(-1, distribution = true)
    fun nextDistMonth() = shiftMonth(1, distribution = true)
    fun previousStatsMonth() = shiftMonth(-1, distribution = false)
    fun nextStatsMonth() = shiftMonth(1, distribution = false)

    private fun shiftMonth(amount: Long, distribution: Boolean) {
        _state.update {
            if (distribution) it.copy(distMonth = it.distMonth.plusMonths(amount))
            else it.copy(statsMonth = it.statsMonth.plusMonths(amount))
        }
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

    private suspend fun rangeStats(from: LocalDate, to: LocalDate) =
        when {
            taskId != null -> focusRepository.statisticsForTask(taskId, from, to)
            else -> focusRepository.statisticsForTag(tagId, from, to)
        }

    class Factory(
        private val focusRepository: FocusRepository,
        private val statsRepository: StatsRepository,
        private val taskId: String?,
        private val tagId: String?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DetailViewModel(focusRepository, statsRepository, taskId, tagId) as T
    }
}

@Composable
fun DetailRoute(
    taskId: String?,
    tagId: String?,
    onBack: () -> Unit,
    focusRepository: FocusRepository,
    statsRepository: StatsRepository,
) {
    val viewModel: DetailViewModel = viewModel(
        key = "detail-${taskId ?: tagId}",
        factory = DetailViewModel.Factory(focusRepository, statsRepository, taskId, tagId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(Dimens.GapSm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 20.sp, color = Palette.Sub)
            }
            Spacer(Modifier.width(2.dp))
            Text(
                if (state.title.isEmpty()) "时长统计" else "时长统计-${state.title}",
                style = MaterialTheme.typography.titleMedium,
                color = Palette.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            state.tagChip?.let { chip ->
                Spacer(Modifier.width(Dimens.GapSm))
                Text(
                    chip,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .widthIn(max = 108.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(Dimens.GapMd))

        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${state.days} 天", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Palette.Ink)
                    Text("累计天数", style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
                }
                Box(Modifier.width(1.dp).height(36.dp).background(Palette.Divider))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        formatDurationCompact(state.totalMillis),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Palette.Ink,
                    )
                    Text("累计专注", style = MaterialTheme.typography.labelSmall, color = Palette.Sub)
                }
            }
        }
        Spacer(Modifier.height(Dimens.GapMd))

        DurationCharts(
            state.distMonth, state.statsMonth, state.year,
            state.monthBuckets, state.distDays, state.monthDaily, state.yearMonthly,
            viewModel::previousDistMonth, viewModel::nextDistMonth,
            viewModel::previousStatsMonth, viewModel::nextStatsMonth,
            viewModel::previousYear, viewModel::nextYear,
        )
        Spacer(Modifier.height(Dimens.GapXl))
    }
}
