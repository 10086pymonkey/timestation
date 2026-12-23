package com.personal.timestation.data.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import com.personal.timestation.data.local.AppDatabase
import com.personal.timestation.notify.ReminderScheduler
import com.personal.timestation.timer.TimerAlarm
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 全量备份与恢复（M7）。
 *
 * 格式（T53）：单个 JSON 文件
 * `{formatVersion, app, appVersion, schemaVersion, exportedAtEpochMillis, tables:{表名:[{列:值}]}}`。
 * 行按列名写读：旧版本备份缺少的增量列在导入时取当前 schema 默认值，
 * 因此「加列带默认值」类迁移的旧备份可直接导入；其余不兼容一律拒绝。
 *
 * 可靠性（T54，PRD 13）：恢复是「校验 → 单事务清空重写」；
 * 校验失败或写入抛异常时事务回滚，原库保持原样。运行中计时按 D11b 阻止恢复（T52）。
 */
class BackupManager(
    private val context: Context,
    private val database: AppDatabase,
    private val reminderScheduler: ReminderScheduler,
    /** 是否存在活动计时（RUNNING/PAUSED）；由 TimerController 提供。 */
    private val hasActiveTimer: () -> Boolean,
) {

    data class BackupSummary(
        val exportedAtEpochMillis: Long,
        val schemaVersion: Int,
        val appVersion: String,
        val rowsPerTable: Map<String, Int>,
    ) {
        val totalRows: Int get() = rowsPerTable.values.sum()
    }

    sealed class RestoreOutcome {
        /** 预检通过，等待用户确认。 */
        data class Ready(val summary: BackupSummary) : RestoreOutcome()

        /** D11b：有计时在跑，阻止恢复。 */
        data object BlockedByActiveTimer : RestoreOutcome()

        data class Rejected(val reason: String) : RestoreOutcome()

        data class Success(val summary: BackupSummary) : RestoreOutcome()

        /** 事务失败已回滚，原数据未动。 */
        data class Failed(val reason: String) : RestoreOutcome()
    }

    // ---------------------------------------------------------------- 导出

    suspend fun exportTo(uri: Uri): Result<BackupSummary> = runCatching {
        val db = database.openHelper.writableDatabase
        val tables = JSONObject()
        val perTable = mutableMapOf<String, Int>()
        for (table in TABLES) {
            val array = JSONArray()
            db.query("SELECT * FROM \"$table\"").use { cursor ->
                val names = cursor.columnNames
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    for (i in names.indices) {
                        when (cursor.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> row.put(names[i], JSONObject.NULL)
                            android.database.Cursor.FIELD_TYPE_INTEGER -> row.put(names[i], cursor.getLong(i))
                            android.database.Cursor.FIELD_TYPE_FLOAT -> row.put(names[i], cursor.getDouble(i))
                            android.database.Cursor.FIELD_TYPE_BLOB -> row.put(
                                names[i],
                                blobJson(Base64.encodeToString(cursor.getBlob(i), Base64.NO_WRAP)),
                            )
                            else -> row.put(names[i], cursor.getString(i) ?: JSONObject.NULL)
                        }
                    }
                    array.put(row)
                }
            }
            tables.put(table, array)
            perTable[table] = array.length()
        }

        val root = JSONObject().apply {
            put("formatVersion", FORMAT_VERSION)
            put("app", APP_ID)
            put("appVersion", appVersion())
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtEpochMillis", System.currentTimeMillis())
            put("tables", tables)
        }

        context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
            stream.write(root.toString(2).toByteArray(Charsets.UTF_8))
        } ?: throw IllegalStateException("无法写入所选位置")

        BackupSummary(
            exportedAtEpochMillis = root.getLong("exportedAtEpochMillis"),
            schemaVersion = SCHEMA_VERSION,
            appVersion = root.getString("appVersion"),
            rowsPerTable = perTable,
        )
    }

    // ---------------------------------------------------------------- 恢复

    /** 第一步：只读解析与校验，不碰数据库；把结果给用户确认。 */
    suspend fun precheck(uri: Uri): RestoreOutcome {
        if (hasActiveTimer()) return RestoreOutcome.BlockedByActiveTimer
        val parsed = parse(uri) ?: return RestoreOutcome.Rejected(
            "文件无法解析为备份（可能已损坏、被截断，或不是本应用的备份文件）"
        )
        val (root, summary) = parsed

        val format = root.optInt("formatVersion", -1)
        if (format != FORMAT_VERSION) {
            return RestoreOutcome.Rejected("备份格式版本不兼容（文件 v$format，本机支持 v$FORMAT_VERSION）")
        }
        val app = root.optString("app", "")
        if (app != APP_ID) {
            return RestoreOutcome.Rejected("这不是「时光驿站」的备份文件")
        }
        val schema = root.optInt("schemaVersion", -1)
        if (schema <= 0) {
            return RestoreOutcome.Rejected("备份缺少数据库版本信息，无法确认兼容性")
        }
        if (schema != SCHEMA_VERSION) {
            return RestoreOutcome.Rejected(
                "备份数据库版本不兼容（文件 v$schema，本机 v$SCHEMA_VERSION）"
            )
        }

        val tables = root.optJSONObject("tables") ?: return RestoreOutcome.Rejected("备份缺少数据内容")
        for (table in TABLES) {
            val array = tables.optJSONArray(table) ?: return RestoreOutcome.Rejected("备份缺少数据内容")
            // 重复主键（M7-05）：同一表内主键列出现重复值时整体拒绝。
            val pkColumns = primaryKeyOf(table)
            if (pkColumns.isNotEmpty()) {
                val seen = HashSet<String>()
                for (i in 0 until array.length()) {
                    val row = array.optJSONObject(i) ?: return RestoreOutcome.Rejected("$table 表第 ${i + 1} 行不是有效对象")
                    val key = pkColumns.joinToString("/") { row.opt(it)?.toString().orEmpty() }
                    if (!seen.add(key)) {
                        return RestoreOutcome.Rejected("$table 表存在重复记录（主键 $key），备份可能已损坏")
                    }
                }
            }
        }
        return RestoreOutcome.Ready(summary.copy(rowsPerTable = tableRows(tables)))
    }

    /** 第二步：用户确认后执行；单事务替换，失败回滚（T54）。 */
    suspend fun restore(uri: Uri): RestoreOutcome {
        // 再查一次：预检到确认之间计时可能已开始（D11b）。
        if (hasActiveTimer()) return RestoreOutcome.BlockedByActiveTimer
        val parsed = parse(uri) ?: return RestoreOutcome.Rejected("文件无法解析为备份，已取消恢复")
        val (root, _) = parsed
        if (root.optInt("formatVersion", -1) != FORMAT_VERSION ||
            root.optString("app") != APP_ID ||
            root.optInt("schemaVersion", -1) != SCHEMA_VERSION
        ) {
            return RestoreOutcome.Rejected("备份校验未通过，已取消恢复（原数据未改动）")
        }
        val tables = root.optJSONObject("tables")
        if (tables == null || TABLES.any { tables.optJSONArray(it) == null }) {
            return RestoreOutcome.Rejected("备份缺少数据内容，已取消恢复")
        }

        val oldReminderIds = try {
            database.withTransaction {
                if (hasActiveTimer()) return@withTransaction null
                val reminderIds = database.reminderDao().allReminderIds()
                val db = database.openHelper.writableDatabase
                // 子表先删、父表先插：外键校验立即生效，任何一行不合法 → 整体回滚。
                for (table in TABLES.asReversed() + RUNTIME_TABLES) {
                    db.execSQL("DELETE FROM \"$table\"")
                }
                for (table in TABLES) {
                    val array = tables.getJSONArray(table)
                    val columns = tableColumns(table)
                    for (i in 0 until array.length()) {
                        val row = array.getJSONObject(i)
                        insertRow(db, table, columns, row)
                    }
                }
                reminderIds
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            return RestoreOutcome.Failed(
                "恢复失败，当前数据未被改动（${e.message ?: "数据库校验未通过"}）"
            )
        } ?: return RestoreOutcome.BlockedByActiveTimer

        val summary = BackupSummary(
            exportedAtEpochMillis = root.optLong("exportedAtEpochMillis", 0L),
            schemaVersion = root.optInt("schemaVersion", SCHEMA_VERSION),
            appVersion = root.optString("appVersion", ""),
            rowsPerTable = tableRows(tables),
        )
        // 提交之后再替换系统闹钟，事务回滚时保留原有提醒。
        oldReminderIds.forEach { reminderId -> runCatching { reminderScheduler.cancelById(reminderId) } }
        runCatching { reminderScheduler.rebuild() }
        runCatching { TimerAlarm.cancel(context) }
        return RestoreOutcome.Success(summary)
    }

    // ---------------------------------------------------------------- 内部

    private fun parse(uri: Uri): Pair<JSONObject, BackupSummary>? = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        } ?: return null
        val root = JSONObject(text)
        val tables = root.getJSONObject("tables")
        val summary = BackupSummary(
            exportedAtEpochMillis = root.optLong("exportedAtEpochMillis", 0L),
            schemaVersion = root.optInt("schemaVersion", -1),
            appVersion = root.optString("appVersion", ""),
            rowsPerTable = tableRows(tables),
        )
        root to summary
    }.getOrNull()

    private fun tableRows(tables: JSONObject): Map<String, Int> =
        TABLES.associateWith { tables.optJSONArray(it)?.length() ?: 0 }

    private fun insertRow(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
        columns: List<ColumnInfo>,
        row: JSONObject,
    ) {
        val usable = columns.filter { row.has(it.name) }
        require(usable.isNotEmpty()) { "$table 表有一行缺少全部列" }
        val names = usable.joinToString(", ") { "\"${it.name}\"" }
        val placeholders = usable.joinToString(", ") { "?" }
        db.execSQL(
            "INSERT INTO \"$table\" ($names) VALUES ($placeholders)",
            Array(usable.size) { i ->
                val col = usable[i]
                val value = row.get(col.name)
                when {
                    value == JSONObject.NULL -> null
                    value is JSONObject && value.has(BLOB_KEY) -> Base64.decode(value.getString(BLOB_KEY), Base64.NO_WRAP)
                    col.affinity.startsWith("INT") -> (value as Number).toLong()
                    col.affinity.startsWith("REAL") -> (value as Number).toDouble()
                    else -> value.toString()
                }
            },
        )
    }

    private data class ColumnInfo(val name: String, val affinity: String, val pk: Int)

    private fun tableColumns(table: String): List<ColumnInfo> {
        val columns = mutableListOf<ColumnInfo>()
        database.openHelper.writableDatabase.query("PRAGMA table_info(\"$table\")").use { cursor ->
            while (cursor.moveToNext()) {
                columns += ColumnInfo(
                    name = cursor.getString(1),
                    affinity = cursor.getString(2).uppercase(),
                    pk = cursor.getInt(5),
                )
            }
        }
        return columns
    }

    private fun primaryKeyOf(table: String): List<String> =
        tableColumns(table).filter { it.pk > 0 }.sortedBy { it.pk }.map { it.name }

    private fun blobJson(base64: String) = JSONObject().put(BLOB_KEY, base64)

    private fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    companion object {
        const val FORMAT_VERSION = 2
        const val APP_ID = "timestation"
        const val SCHEMA_VERSION = 7
        const val BLOB_KEY = "__blob__"

        /** 用户数据表：导出与恢复都按这个顺序（父表在前，便于人工阅读）。 */
        val TABLES = listOf(
            "tags",
            "tasks",
            "task_versions",
            "recurrence_rules",
            "task_occurrences",
            "occurrence_overrides",
            "completion_records",
            "focus_sessions",
            "focus_segments",
            "check_ins",
            "list_positions",
            "reminders",
            "holiday_days",
            "app_settings",
        )

        /** 运行态表不进备份，但恢复时一并清空，避免残留旧世界的检查点。 */
        val RUNTIME_TABLES = listOf("timer_checkpoint")

        fun suggestedFileName(now: Instant = Instant.now()): String {
            val text = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
                .withZone(ZoneId.systemDefault()).format(now)
            return "时光驿站备份-$text.json"
        }
    }
}
