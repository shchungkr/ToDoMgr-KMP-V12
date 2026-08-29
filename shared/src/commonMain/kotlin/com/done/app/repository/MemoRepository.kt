package com.done.app.repository

import com.done.app.model.MemoModel
import kotlinx.coroutines.flow.Flow

interface MemoRepository {
    fun getAllFlow(): Flow<List<MemoModel>>
    suspend fun getAll(): List<MemoModel>
    suspend fun getById(id: Long): MemoModel?
    suspend fun insert(m: MemoModel)
    suspend fun update(m: MemoModel)
    suspend fun deleteById(id: Long)
}
