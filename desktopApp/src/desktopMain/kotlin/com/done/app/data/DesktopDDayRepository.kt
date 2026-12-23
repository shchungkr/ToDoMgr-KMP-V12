package com.done.app.data

import com.done.app.model.DDayModel
import com.done.app.repository.DDayRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DesktopDDayRepository(private val db: com.done.app.db.AppDatabase) : DDayRepository {

    private val _flow = MutableStateFlow<List<DDayModel>>(emptyList())

    init { refresh() }

    private fun refresh() {
        _flow.value = db.dDayQueries.selectAll().executeAsList().map { mapRow(it) }
    }

    private fun mapRow(r: com.done.app.db.Ddays) = DDayModel(
        id = r.id, title = r.title, note = r.note, dday = r.dday,
        category = r.category, isDone = r.isDone != 0L,
        createdAt = r.createdAt, updatedAt = r.updatedAt, completedAt = r.completedAt,
        isLocked = r.isLocked != 0L,
        isEvent = r.isEvent != 0L, startDate = r.startDate, startTime = r.startTime,
        endTime = r.endTime, googleEventId = r.googleEventId, timeZone = r.timeZone
    )

    override fun getAllFlow(): Flow<List<DDayModel>> = _flow

    suspend fun getAll(): List<DDayModel> = withContext(Dispatchers.IO) {
        db.dDayQueries.selectAll().executeAsList().map { mapRow(it) }
    }

    override suspend fun getById(id: Long): DDayModel? = withContext(Dispatchers.IO) {
        db.dDayQueries.selectById(id).executeAsOneOrNull()?.let { mapRow(it) }
    }

    override suspend fun insert(d: DDayModel) = withContext(Dispatchers.IO) {
        db.dDayQueries.insert(
            d.id, d.title, d.note, d.dday, d.category,
            if (d.isDone) 1L else 0L, d.createdAt, d.updatedAt, d.completedAt,
            if (d.isLocked) 1L else 0L,
            if (d.isEvent) 1L else 0L, d.startDate, d.startTime, d.endTime, d.googleEventId, d.timeZone
        )
        refresh()
    }

    override suspend fun update(d: DDayModel) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        // 편집 화면을 연 뒤에 구글 캘린더 연결(googleEventId)이 붙었으면 그 값을 유지 (중복 생성 방지)
        val old = getById(d.id)
        val gid = d.googleEventId ?: old?.googleEventId
        // D-Day·일정의 완료는 "날짜가 지나서 자동 완료"뿐 → 날짜가 오늘 이후면 완료일 수 없음 (해제)
        val reopen = d.isDone && d.dday >= java.time.LocalDate.now().toString()
        db.dDayQueries.update(
            d.title, d.note, d.dday, d.category,
            if (d.isDone && !reopen) 1L else 0L, now, if (reopen) null else d.completedAt,
            if (d.isLocked) 1L else 0L,
            if (d.isEvent) 1L else 0L, d.startDate, d.startTime, d.endTime, gid, d.timeZone, d.id
        )
        refresh()
    }

    override suspend fun updateRaw(d: DDayModel) = withContext(Dispatchers.IO) {
        db.dDayQueries.insert(
            d.id, d.title, d.note, d.dday, d.category,
            if (d.isDone) 1L else 0L, d.createdAt, d.updatedAt, d.completedAt,
            if (d.isLocked) 1L else 0L,
            if (d.isEvent) 1L else 0L, d.startDate, d.startTime, d.endTime, d.googleEventId, d.timeZone
        )
        refresh()
    }

    /** 일정이면 구글 캘린더 일정도 함께 삭제 (실패해도 삭제는 진행) */
    private fun deleteCalendarEvent(d: DDayModel) {
        val gid = d.googleEventId ?: return
        if (!d.isEvent || !GoogleCalendar.service.isConnected) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { GoogleCalendar.service.deleteEvent(gid) }
    }

    override suspend fun delete(d: DDayModel) = withContext(Dispatchers.IO) {
        deleteCalendarEvent(d)
        db.dDayQueries.deleteById(d.id)
        db.deletedLogQueries.insertLog(d.id, "dday", System.currentTimeMillis())
        refresh()
    }

    override suspend fun deleteByIds(ids: List<Long>) = withContext(Dispatchers.IO) {
        ids.forEach {
            db.dDayQueries.selectById(it).executeAsOneOrNull()?.let { r -> deleteCalendarEvent(mapRow(r)) }
            db.dDayQueries.deleteById(it)
            db.deletedLogQueries.insertLog(it, "dday", System.currentTimeMillis())
        }
        refresh()
    }
    suspend fun clearCategory(cat: String) = withContext(Dispatchers.IO) {
        db.dDayQueries.clearCategory(cat)
        refresh()
    }

}
