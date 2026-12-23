package com.personal.timestation.data.repository

import com.personal.timestation.data.local.CheckInDao
import com.personal.timestation.data.local.CheckInEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * 打卡读写：早起 / 睡觉。独立于专注记录，不写会话片段。
 * 一天每种类型只留首次，重复点击不新增、不覆盖时间（2026-11-04 口径）。
 */
class CheckInRepository(private val checkInDao: CheckInDao) {

    fun observeDay(day: LocalDate): Flow<List<CheckInEntity>> =
        checkInDao.observeBetween(day.toEpochDay(), day.toEpochDay())

    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<CheckInEntity>> =
        checkInDao.observeBetween(from.toEpochDay(), to.toEpochDay())

    /** 返回是否写入；已存在当天同类型记录时返回 false。 */
    suspend fun checkIn(type: String, atMillis: Long = System.currentTimeMillis()): Boolean {
        val zone = ZoneId.systemDefault()
        val epochDay = Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate().toEpochDay()
        val row = CheckInEntity(
            id = UUID.randomUUID().toString(),
            type = type,
            epochDay = epochDay,
            atEpochMillis = atMillis,
            createdAtEpochMillis = System.currentTimeMillis(),
        )
        return checkInDao.insertIfAbsent(row) != -1L
    }

    suspend fun checkIns(epochDay: Long): List<CheckInEntity> = checkInDao.forDay(epochDay)
}
