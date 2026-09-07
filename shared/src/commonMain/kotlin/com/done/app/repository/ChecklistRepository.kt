package com.done.app.repository

import com.done.app.model.ChecklistModel
import com.done.app.model.ChecklistItemModel
import kotlinx.coroutines.flow.Flow

interface ChecklistRepository {
    fun getAllFlow(): Flow<List<ChecklistModel>>
    suspend fun getById(id: Long): ChecklistModel?
    suspend fun getByGroupId(groupId: Long, excludeId: Long): List<ChecklistModel>
    suspend fun insert(cl: ChecklistModel)
    suspend fun update(cl: ChecklistModel)
    suspend fun updateRaw(cl: ChecklistModel)  // 동기화 전용: updatedAt 유지
    suspend fun delete(cl: ChecklistModel)
    suspend fun toggleDone(cl: ChecklistModel)

    // 반복 그룹 전체 삭제
    suspend fun deleteGroup(cl: ChecklistModel)

    // 편집 저장 (안드로이드와 동일한 4가지 케이스 처리)
    // detachOnly = true: 반복 해제 시 이 항목만 그룹에서 분리 (나머지 회차 유지)
    suspend fun saveEdit(
        orig: ChecklistModel,
        updated: ChecklistModel,
        addedItems: List<String>,
        deletedItemIds: List<Long>,
        detachOnly: Boolean = false
    )

    fun getAllItemsFlow(): Flow<List<ChecklistItemModel>>
    fun getItemsFlow(id: Long): Flow<List<ChecklistItemModel>>
    suspend fun getItems(id: Long): List<ChecklistItemModel>
    suspend fun insertItem(item: ChecklistItemModel)
    suspend fun updateItem(item: ChecklistItemModel)
    suspend fun deleteItem(itemId: Long)
    suspend fun deleteAllItems(checklistId: Long)

    // 그룹 전체에 항목 동기화 추가
    suspend fun addItemToGroup(item: ChecklistItemModel)
}
