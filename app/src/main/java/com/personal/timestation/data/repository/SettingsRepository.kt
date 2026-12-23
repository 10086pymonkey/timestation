package com.personal.timestation.data.repository

import com.personal.timestation.data.local.AppSettingEntity
import com.personal.timestation.data.local.SettingsDao
import com.personal.timestation.core.stats.EventGroupMode
import com.personal.timestation.core.stats.EventSort
import com.personal.timestation.core.stats.EventSortField
import com.personal.timestation.core.stats.StatisticsPreset
import com.personal.timestation.core.stats.StatisticsRange
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 主题、格言等设置与业务数据同库，便于备份恢复在同一事务内处理。
 */
class SettingsRepository(private val settingsDao: SettingsDao) {
    private val statisticsLock = Mutex()

    suspend fun reviewRange(): StatisticsRange = readRange(KEY_REVIEW_RANGE)

    suspend fun setReviewRange(range: StatisticsRange) = writeRange(KEY_REVIEW_RANGE, range)

    suspend fun eventRange(): StatisticsRange = readRange(KEY_EVENT_RANGE)

    suspend fun setEventRange(range: StatisticsRange) = writeRange(KEY_EVENT_RANGE, range)

    suspend fun eventSort(): EventSort = statisticsLock.withLock {
        val parts = settingsDao.get(KEY_EVENT_SORT)?.split('/')
        if (parts?.size != 3) return@withLock EventSort.Default
        EventSort(
            groupMode = EventGroupMode.entries.firstOrNull { it.name == parts[0] }
                ?: EventSort.Default.groupMode,
            field = EventSortField.entries.firstOrNull { it.name == parts[1] }
                ?: EventSort.Default.field,
            ascending = parts[2].toBooleanStrictOrNull() ?: EventSort.Default.ascending,
        )
    }

    suspend fun setEventSort(sort: EventSort) = statisticsLock.withLock {
        val value = "${sort.groupMode.name}/${sort.field.name}/${sort.ascending}"
        settingsDao.put(AppSettingEntity(KEY_EVENT_SORT, value))
    }

    private suspend fun readRange(key: String): StatisticsRange = statisticsLock.withLock {
        val parts = settingsDao.get(key)?.split('/') ?: return@withLock StatisticsRange.Default
        when (parts.size) {
            1 -> StatisticsPreset.entries.find { it.name == parts[0] }
                ?.let { StatisticsRange.Recent(it) }
            2 -> runCatching {
                StatisticsRange.Custom(LocalDate.parse(parts[0]), LocalDate.parse(parts[1]))
            }.getOrNull()
            else -> null
        } ?: StatisticsRange.Default
    }

    private suspend fun writeRange(key: String, range: StatisticsRange) {
        val value = when (range) {
            StatisticsRange.Default -> "default"
            is StatisticsRange.Recent -> range.preset.name
            is StatisticsRange.Custom -> "${range.dates.start}/${range.dates.endInclusive}"
        }
        statisticsLock.withLock { settingsDao.put(AppSettingEntity(key, value)) }
    }

    fun observeThemeId(): Flow<String?> = settingsDao.observe(KEY_THEME)

    suspend fun themeId(): String? = settingsDao.get(KEY_THEME)

    suspend fun setThemeId(id: String) {
        settingsDao.put(AppSettingEntity(KEY_THEME, id))
    }

    fun observeMotto(): Flow<String?> = settingsDao.observe(KEY_MOTTO)

    suspend fun motto(): String? = settingsDao.get(KEY_MOTTO)

    suspend fun setMotto(text: String) {
        settingsDao.put(AppSettingEntity(KEY_MOTTO, text))
    }

    /** 休息时长按 D07 默认 5 分钟，可在 1—30 分钟内调整。 */
    suspend fun restMinutes(): Int = settingsDao.get(KEY_REST_MINUTES)?.toIntOrNull()
        ?.coerceIn(MIN_REST_MINUTES, MAX_REST_MINUTES) ?: DEFAULT_REST_MINUTES

    suspend fun setRestMinutes(minutes: Int) {
        settingsDao.put(AppSettingEntity(KEY_REST_MINUTES, minutes.coerceIn(MIN_REST_MINUTES, MAX_REST_MINUTES).toString()))
    }

    /** 自定义番茄时长，默认 25 分钟。 */
    suspend fun customMinutes(): Int = settingsDao.get(KEY_CUSTOM_MINUTES)?.toIntOrNull()
        ?.coerceIn(MIN_MINUTES, MAX_MINUTES) ?: DEFAULT_CUSTOM_MINUTES

    suspend fun setCustomMinutes(minutes: Int) {
        settingsDao.put(AppSettingEntity(KEY_CUSTOM_MINUTES, minutes.coerceIn(MIN_MINUTES, MAX_MINUTES).toString()))
    }

    companion object {
        private const val KEY_REVIEW_RANGE = "statistics.review.range"
        private const val KEY_EVENT_RANGE = "statistics.events.range"
        private const val KEY_EVENT_SORT = "statistics.events.sort"
        const val KEY_THEME = "theme.id"
        const val KEY_MOTTO = "focus.motto"
        const val KEY_REST_MINUTES = "focus.rest.minutes"
        const val KEY_CUSTOM_MINUTES = "focus.custom.minutes"

        const val DEFAULT_REST_MINUTES = 5
        const val MIN_REST_MINUTES = 1
        const val MAX_REST_MINUTES = 30
        const val DEFAULT_CUSTOM_MINUTES = 25
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 180
    }
}
