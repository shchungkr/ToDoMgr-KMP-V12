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
    val isLocked: Boolean = false,
    val repeatNextWeek: Boolean = false,  // 주간운동: 완료 시 다음 주 체크리스트 자동 생성
    val dueTime: String? = null,           // 마감 시간 "HH:mm" (할일과 동일, 선택)
    val showInCalendar: Boolean = false   // 구글 캘린더에 표시 (☐/☑ 제목 (완료/전체))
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