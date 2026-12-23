package com.personal.timestation.data.holiday

import android.content.Context
import android.util.Log
import com.personal.timestation.data.local.AppSettingEntity
import com.personal.timestation.data.local.HolidayDao
import com.personal.timestation.data.local.HolidayDayEntity
import com.personal.timestation.data.local.SettingsDao
import com.personal.timestation.data.recurrence.WorkdayCalendar
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 节假日数据状态，用于设置页与月历提示。 */
data class HolidayStatus(
    val coveredYears: List<Int>,
    val lastSyncEpochMillis: Long?,
    val missingYears: List<Int>,
    val lastError: String? = null,
)

/**
 * 中国大陆节假日与调休。
 *
 * 数据源：holiday-cn（每个年度文件标注对应的国务院公告链接），
 * 只取 `date / name / isOffDay` 三项，不自行推算、不伪造调休。
 *
 * 三级来源，优先级从高到低：
 * 1. 联网刷新（可用时覆盖缓存）；
 * 2. 数据库缓存；
 * 3. 安装包内置的近年数据（保证首次安装断网也能用）。
 *
 * 某年数据尚未公布时（年度文件 days 为空），该年不写入任何调休记录，
 * 只按周末判断，并在状态里标记 missingYears（PRD 12.2 不允许默默伪造）。
 */
class HolidayRepository(
    private val context: Context,
    private val holidayDao: HolidayDao,
    private val settingsDao: SettingsDao,
) {

    suspend fun bootstrap(nowMillis: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            if (holidayDao.count() == 0) {
                importBundled()
            }
            if (isStale(nowMillis) && !attemptedRecently(nowMillis)) {
                runCatching { fetchYears(targetYears()) }
                    .onFailure { Log.w(TAG, "节假日刷新失败，继续使用缓存: ${it.message}") }
            }
        }
    }

    /** 供生成与展示使用的快照。 */
    suspend fun calendar(fromEpochDay: Long, toEpochDay: Long): WorkdayCalendar =
        withContext(Dispatchers.IO) {
            val rows = holidayDao.between(fromEpochDay, toEpochDay)
            val years = holidayDao.distinctYears()
            WorkdayCalendar(rows.associateBy { it.epochDay }, years.toSet())
        }

    suspend fun status(): HolidayStatus = withContext(Dispatchers.IO) {
        val coveredYears = holidayDao.distinctYears().sorted()
        HolidayStatus(
            coveredYears = coveredYears,
            lastSyncEpochMillis = settingsDao.get(KEY_LAST_SYNC)?.toLongOrNull(),
            // 已覆盖的年份不再报「未公布」：兼容旧版本写下的脏值（M8）。
            missingYears = (settingsDao.get(KEY_MISSING)?.split(',')?.mapNotNull { it.toIntOrNull() } ?: emptyList())
                .filterNot { it in coveredYears },
        )
    }

    /** 手动刷新：返回 null 表示成功，否则返回可直接展示的错误原因。 */
    suspend fun refresh(nowMillis: Long = System.currentTimeMillis()): String? =
        withContext(Dispatchers.IO) {
            runCatching { fetchYears(targetYears()) }
                .onSuccess { settingsDao.put(AppSettingEntity(KEY_LAST_SYNC, nowMillis.toString())) }
                .exceptionOrNull()
                ?.let { "更新失败：${it.message ?: it.javaClass.simpleName}（已缓存的年份仍可正常使用）" }
        }

    /** 失败后 6 小时内不再重试，避免每次冷启动都等超时。 */
    private suspend fun attemptedRecently(nowMillis: Long): Boolean {
        val last = settingsDao.get(KEY_LAST_ATTEMPT)?.toLongOrNull() ?: return false
        return nowMillis - last < RETRY_INTERVAL_MILLIS
    }

    private suspend fun isStale(nowMillis: Long): Boolean {
        val last = settingsDao.get(KEY_LAST_SYNC)?.toLongOrNull() ?: return true
        if (nowMillis - last < SYNC_INTERVAL_MILLIS) return false
        // 新的一年还没数据时，即使刚同步过也要再试（国务院通常在年末公布次年安排）。
        return true
    }

    private fun targetYears(): List<Int> {
        val year = LocalDate.now().year
        return listOf(year - 1, year, year + 1)
    }

    private suspend fun importBundled() {
        val years = context.assets.list(ASSET_DIR)?.mapNotNull { it.removeSuffix(".json").toIntOrNull() }
            ?: emptyList()
        val all = mutableListOf<HolidayDayEntity>()
        years.forEach { year ->
            val text = runCatching {
                context.assets.open("$ASSET_DIR/$year.json").bufferedReader().use { it.readText() }
            }.getOrNull() ?: return@forEach
            all += parse(text, year, source = SOURCE_BUNDLED)
        }
        if (all.isNotEmpty()) {
            runBlockingUpsert(all)
        }
    }

    private suspend fun runBlockingUpsert(days: List<HolidayDayEntity>) {
        holidayDao.upsertAll(days)
        val years = days.map { LocalDate.ofEpochDay(it.epochDay).year }.distinct().sorted()
        if (years.isNotEmpty()) {
            settingsDao.put(AppSettingEntity(KEY_COVERED, years.joinToString(",")))
        }
    }

    private suspend fun fetchYears(years: List<Int>) {
        settingsDao.put(AppSettingEntity(KEY_LAST_ATTEMPT, System.currentTimeMillis().toString()))
        val fetched = mutableListOf<HolidayDayEntity>()
        // 「未公布」只统计**拿到了文件但内容为空**的年份。取不到文件是网络问题，
        // 不能写成「尚未公布」，否则会和「已覆盖」自相矛盾（M8 修）。
        val notPublished = mutableListOf<Int>()
        var unreachable = 0
        val now = System.currentTimeMillis()
        years.forEach { year ->
            val body = runCatching { httpGet("$BASE_URL/$year.json") }.getOrNull()
            if (body == null) {
                unreachable++
                return@forEach
            }
            val parsed = parse(body, year, source = SOURCE_NETWORK)
            if (parsed.isEmpty()) notPublished += year else fetched += parsed.map { it.copy(updatedAtEpochMillis = now) }
        }
        if (fetched.isNotEmpty()) {
            holidayDao.upsertAll(fetched)
            settingsDao.put(AppSettingEntity(KEY_LAST_SYNC, now.toString()))
        }
        // 已内置/已覆盖的年份不重复标「未公布」，即使网络源缺这一年。
        val covered = holidayDao.distinctYears().toSet()
        val missing = notPublished.filterNot { it in covered }
        if (unreachable < years.size) {
            settingsDao.put(AppSettingEntity(KEY_MISSING, missing.sorted().joinToString(",")))
        }
        if (fetched.isEmpty() && unreachable == years.size) {
            throw IllegalStateException("网络不可用")
        }
    }

    private fun parse(text: String, fallbackYear: Int, source: String): List<HolidayDayEntity> {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val year = root.optInt("year", fallbackYear)
        val days = root.optJSONArray("days") ?: return emptyList()
        val now = System.currentTimeMillis()
        return buildList {
            for (i in 0 until days.length()) {
                val item = days.optJSONObject(i) ?: continue
                val date = item.optString("date").takeIf { it.isNotBlank() } ?: continue
                val epochDay = runCatching { LocalDate.parse(date).toEpochDay() }.getOrNull() ?: continue
                add(
                    HolidayDayEntity(
                        // 同日可能被多个节日共用（如 2025 国庆中秋），只保留一条，名称合并展示交给 UI。
                        epochDay = epochDay,
                        isWorkday = !item.optBoolean("isOffDay", true),
                        name = item.optString("name").takeIf { it.isNotBlank() },
                        source = source,
                        dataVersion = year.toString(),
                        updatedAtEpochMillis = now,
                    )
                )
            }
        }.distinctBy { it.epochDay }
    }

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "HolidayRepo"
        private const val BASE_URL = "https://raw.githubusercontent.com/NateScarlet/holiday-cn/master"
        private const val ASSET_DIR = "holidays"
        private const val KEY_LAST_SYNC = "holiday_last_sync"
        private const val KEY_MISSING = "holiday_missing_years"
        private const val KEY_COVERED = "holiday_years"
        private const val KEY_LAST_ATTEMPT = "holiday_last_attempt"
        private const val SYNC_INTERVAL_MILLIS = 7L * 24 * 60 * 60 * 1000
        private const val RETRY_INTERVAL_MILLIS = 6L * 60 * 60 * 1000
        private const val SOURCE_NETWORK = "holiday-cn"
        private const val SOURCE_BUNDLED = "holiday-cn/bundled"
    }
}
