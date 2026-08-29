package com.done.app.repository

import com.done.app.model.DDayModel
import kotlinx.coroutines.flow.Flow

interface DDayRepository {
    fun getAllFlow(): Flow<List<DDayModel>>
    suspend fun getById(id: Long): DDayModel?
    suspend fun insert(d: DDayModel)
    suspend fun update(d: DDayModel)
    suspend fun updateRaw(d: DDayModel)  // 동기화 전용
    suspend fun delete(d: DDayModel)
    suspend fun deleteByIds(ids: List<Long>)
}
