package com.done.app.repository

import com.done.app.model.TaskModel
import kotlinx.coroutines.flow.Flow

interface TaskRepository {
    fun getAllFlow(): Flow<List<TaskModel>>
    suspend fun getById(id: Long): TaskModel?
    suspend fun insert(task: TaskModel)
    suspend fun update(task: TaskModel)
    suspend fun updateRaw(task: TaskModel)  // 동기화 전용: updatedAt 유지
    suspend fun delete(task: TaskModel)
    suspend fun toggleDone(task: TaskModel)
    suspend fun getByRepeatGroupId(groupId: Long, excludeId: Long): List<TaskModel>
    suspend fun deleteGroup(task: TaskModel)
    // detachOnly = true: 반복 해제 시 이 항목만 그룹에서 분리 (나머지 회차 유지)
    suspend fun saveEdit(orig: TaskModel, updated: TaskModel, detachOnly: Boolean = false)
}
