package com.done.app.model

data class TaskModel(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val note: String = "",
    val dueDate: String? = null,
    val dueTime: String? = null,
    val category: String? = null,
    val repeat: RepeatType = RepeatType.NONE,
    val repeatDays: String = "",
    val repeatEndDate: String? = null,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val repeatGroupId: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val startDate: String? = null,
    val isLocked: Boolean = false
)
