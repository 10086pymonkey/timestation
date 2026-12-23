package com.personal.timestation.data.repository

import com.personal.timestation.data.local.ListOrderDao
import com.personal.timestation.data.local.ListPositionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ListOrderRepository(private val dao: ListOrderDao) {

    fun observePositions(): Flow<Map<String, Int>> =
        dao.observeAll().map { rows -> rows.associate { it.entryKey to it.position } }

    /** 按给定顺序写入位置；顺序来自界面最终展示顺序。 */
    suspend fun applyOrder(orderedKeys: List<String>) {
        if (orderedKeys.isEmpty()) return
        dao.upsertAll(orderedKeys.mapIndexed { index, key -> ListPositionEntity(key, index) })
    }
}
