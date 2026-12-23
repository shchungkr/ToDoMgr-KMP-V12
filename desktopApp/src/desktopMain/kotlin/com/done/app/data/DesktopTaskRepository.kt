package com.done.app.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.done.app.db.AppDatabase
import com.done.app.model.RepeatType
import com.done.app.model.TaskModel
import com.done.app.repository.TaskRepository
import com.done.app.util.DateUtil
import com.done.app.util.RepeatSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DesktopTaskRepository(
    val db: AppDatabase,
    private val repeatSettings: RepeatSettingsStore? = null
) : TaskRepository {

    private fun mapToModel(
        id: Long, title: String, note: String,
        dueDate: String?, dueTime: String?, category: String?,
        repeat: String, repeatDays: String, repeatEndDate: String?,
        isDone: Long, createdAt: Long, repeatGroupId: Long?,
        updatedAt: Long, completedAt: Long?, startDate: String? = null,
        isLocked: Long = 0L, googleEventId: String? = null, showInCalendar: Long = 0L
    ) = TaskModel(
        id = id, title = title, note = note,
        dueDate = dueDate, dueTime = dueTime, category = category,
        repeat = runCatching { RepeatType.valueOf(repeat) }.getOrDefault(RepeatType.NONE),
        repeatDays = repeatDays, repeatEndDate = repeatEndDate,
        isDone = isDone != 0L, createdAt = createdAt, repeatGroupId = repeatGroupId,
        updatedAt = updatedAt, completedAt = completedAt, startDate = startDate,
        isLocked = isLocked != 0L, googleEventId = googleEventId, showInCalendar = showInCalendar != 0L
    )

    override fun getAllFlow(): Flow<List<TaskModel>> =
        db.taskQueries.selectAll().asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.map { mapToModel(it.id, it.title, it.note, it.dueDate, it.dueTime,
                it.category, it.repeat, it.repeatDays, it.repeatEndDate,
                it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.googleEventId, it.showInCalendar) }
        }

    override suspend fun getById(id: Long): TaskModel? = withContext(Dispatchers.IO) {
        db.taskQueries.selectById(id).executeAsOneOrNull()?.let {
            mapToModel(it.id, it.title, it.note, it.dueDate, it.dueTime,
                it.category, it.repeat, it.repeatDays, it.repeatEndDate,
                it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.googleEventId, it.showInCalendar)
        }
    }

    override suspend fun getByRepeatGroupId(groupId: Long, excludeId: Long): List<TaskModel> =
        withContext(Dispatchers.IO) {
            db.taskQueries.selectByGroupId(groupId, excludeId).executeAsList()
                .map { mapToModel(it.id, it.title, it.note, it.dueDate, it.dueTime,
                    it.category, it.repeat, it.repeatDays, it.repeatEndDate,
                    it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.googleEventId, it.showInCalendar) }
        }

    override suspend fun insert(task: TaskModel) = withContext(Dispatchers.IO) {
        db.taskQueries.insert(
            task.id, task.title, task.note, task.dueDate, task.dueTime, task.category,
            task.repeat.name, task.repeatDays, task.repeatEndDate,
            if (task.isDone) 1L else 0L, task.createdAt, task.repeatGroupId,
            task.updatedAt, task.completedAt, task.startDate, if (task.isLocked) 1L else 0L, task.googleEventId
        )
        db.taskQueries.setShowInCalendar(if (task.showInCalendar) 1L else 0L, task.id)
    }

    // 사용자 편집: updatedAt 현재 시각으로 갱신
    override suspend fun update(task: TaskModel) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.taskQueries.update(
            task.title, task.note, task.dueDate, task.dueTime, task.category,
            task.repeat.name, task.repeatDays, task.repeatEndDate,
            if (task.isDone) 1L else 0L, task.repeatGroupId, now, task.completedAt, task.startDate,
            if (task.isLocked) 1L else 0L, task.googleEventId, task.id
        )
        db.taskQueries.setShowInCalendar(if (task.showInCalendar) 1L else 0L, task.id)
    }

    // 동기화 수신: updatedAt 그대로 유지
    override suspend fun updateRaw(task: TaskModel) = withContext(Dispatchers.IO) {
        db.taskQueries.update(
            task.title, task.note, task.dueDate, task.dueTime, task.category,
            task.repeat.name, task.repeatDays, task.repeatEndDate,
            if (task.isDone) 1L else 0L, task.repeatGroupId, task.updatedAt, task.completedAt, task.startDate,
            if (task.isLocked) 1L else 0L, task.googleEventId, task.id
        )
        db.taskQueries.setShowInCalendar(if (task.showInCalendar) 1L else 0L, task.id)
    }

    override suspend fun delete(task: TaskModel) = withContext(Dispatchers.IO) {
        // 구글 캘린더에 등록된 일정이면 함께 삭제 (실패해도 할일 삭제는 진행)
        task.googleEventId?.let { eid ->
            if (GoogleCalendar.service.isConnected) {
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    GoogleCalendar.service.deleteEvent(eid)
                }
            }
        }
        db.taskQueries.delete(task.id)
        db.deletedLogQueries.insertLog(task.id, "task", System.currentTimeMillis())
    }

    suspend fun deleteById(id: Long) = withContext(Dispatchers.IO) {
        db.taskQueries.deleteById(id)
    }

    suspend fun clearCategory(cat: String) = withContext(Dispatchers.IO) {
        db.taskQueries.clearCategory(cat)
    }

    override suspend fun deleteGroup(task: TaskModel) {
        val groupId = task.repeatGroupId
        if (groupId != null) {
            getByRepeatGroupId(groupId, task.id).forEach { delete(it) }
        }
        delete(task)
    }

    override suspend fun toggleDone(task: TaskModel) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val newDone = !task.isDone
        update(task.copy(isDone = newDone, updatedAt = now,
            completedAt = if (newDone) now else null))
    }

    // 신규 저장: 반복 시 그룹 ID 부여 후 count개 사전 생성
    suspend fun saveNew(task: TaskModel) {
        val rs = repeatSettings
        if (rs != null && task.repeat != RepeatType.NONE) {
            val weeklyDay  = rs.getWeeklyDay()
            val monthlyDay = rs.getMonthlyDay()
            val groupId    = task.id
            val firstDate  = DateUtil.firstRepeatDate(task.repeat, weeklyDay, monthlyDay)
            val first      = task.copy(dueDate = firstDate, repeatGroupId = groupId, repeatEndDate = null)
            insert(first)
            val count = when (task.repeat) {
                RepeatType.DAILY   -> rs.getDailyCount()
                RepeatType.WEEKLY  -> rs.getWeeklyCount()
                RepeatType.MONTHLY -> rs.getMonthlyCount()
                else -> 1
            }
            var prevDate = firstDate
            repeat(count - 1) { i ->
                val next = DateUtil.nextRepeatDate(prevDate, task.repeat,
                    weeklyDay = weeklyDay, monthlyDay = monthlyDay)
                val newId = System.currentTimeMillis() + i + 1
                insert(first.copy(id = newId, dueDate = next, isDone = false, createdAt = newId))
                prevDate = next
            }
        } else {
            insert(task)
        }
    }

    // 편집 저장: 체크리스트와 동일한 4가지 케이스 처리
    override suspend fun saveEdit(orig: TaskModel, updated: TaskModel, detachOnly: Boolean) {
        val wasRepeat     = orig.repeat != RepeatType.NONE
        val nowRepeat     = updated.repeat != RepeatType.NONE
        val repeatChanged = orig.repeat != updated.repeat

        when {
            // ① 반복 → 일반: 그룹 전체 삭제 후 단일 할일 생성
            // ① 반복 → 일반: 이 항목은 제자리에서 일반으로 전환 (id 유지 → 첨부파일 보존)
            //    detachOnly = true  → 이 항목만 분리, 나머지 회차 유지
            //    detachOnly = false → 그룹 정리, 나머지 회차 삭제
            wasRepeat && !nowRepeat -> {
                if (!detachOnly) {
                    orig.repeatGroupId?.let { gid ->
                        getByRepeatGroupId(gid, orig.id).forEach { delete(it) }
                    }
                }
                update(updated.copy(repeatGroupId = null))
            }
            // ② 반복 주기 변경 or 일반→반복: (그룹) 삭제 후 새 반복 시리즈 생성
            repeatChanged -> {
                if (wasRepeat) deleteGroup(orig) else delete(orig)
                val newId = System.currentTimeMillis()
                saveNew(updated.copy(id = newId, repeatGroupId = null, isDone = false, createdAt = newId))
            }
            // ③ 반복 유지 + 내용 변경: 그룹 전체 제목/카테고리/메모 동기화
            wasRepeat && !repeatChanged -> {
                val now = System.currentTimeMillis()
                update(updated.copy(updatedAt = now))
                val groupId = orig.repeatGroupId
                if (groupId != null) {
                    getByRepeatGroupId(groupId, orig.id).forEach { sibling ->
                        update(sibling.copy(
                            title = updated.title,
                            showInCalendar = updated.showInCalendar,
                            category = updated.category,
                            note = updated.note,
                            dueTime = updated.dueTime,
                            updatedAt = now
                        ))
                    }
                }
            }
            // ④ 일반 → 일반: 단순 업데이트
            else -> update(updated.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    // Sync용
    suspend fun getAll(): List<TaskModel> = withContext(Dispatchers.IO) {
        db.taskQueries.selectAll().executeAsList().map {
            mapToModel(it.id, it.title, it.note, it.dueDate, it.dueTime,
                it.category, it.repeat, it.repeatDays, it.repeatEndDate,
                it.isDone, it.createdAt, it.repeatGroupId, it.updatedAt, it.completedAt, it.startDate, it.isLocked, it.googleEventId, it.showInCalendar)
        }
    }

    suspend fun upsert(task: TaskModel) = withContext(Dispatchers.IO) {
        db.taskQueries.insert(
            task.id, task.title, task.note, task.dueDate, task.dueTime, task.category,
            task.repeat.name, task.repeatDays, task.repeatEndDate,
            if (task.isDone) 1L else 0L, task.createdAt, task.repeatGroupId,
            task.updatedAt, task.completedAt, task.startDate, if (task.isLocked) 1L else 0L, task.googleEventId
        )
        db.taskQueries.setShowInCalendar(if (task.showInCalendar) 1L else 0L, task.id)
    }
}
