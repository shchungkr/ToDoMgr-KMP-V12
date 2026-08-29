package com.done.app.model

data class ChecklistModel(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val note: String = "",
    val dueDate: String? = null,
    val category: String? = null,
    val repeat: RepeatType = RepeatType.NONE,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val repeatGroupId: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val startDate: String? = null,
    val isLocked: Boolean = false
)

data class ChecklistItemModel(
    val id: Long = 0,
    val checklistId: Long,
    val title: String,
    val isDone: Boolean = false,
    val order: Int = 0,
    val isLocked: Boolean = false,
    val memo: String? = null,
)