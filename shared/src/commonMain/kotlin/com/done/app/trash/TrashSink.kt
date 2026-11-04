package com.done.app.trash

import com.done.app.model.*

/** 사용자가 삭제한 항목을 휴지통에 기록하는 곳 (삭제 직전에 호출) */
interface TrashSink {
    fun tasks(list: List<TaskModel>)
    fun checklists(list: List<Pair<ChecklistModel, List<ChecklistItemModel>>>)
    fun ddays(list: List<DDayModel>)
    fun memos(list: List<MemoModel>)
}
