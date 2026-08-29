package com.done.app.data

import com.done.app.model.DDayModel
import com.done.app.repository.DDayRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
            if (d.isLocked) 1L else 0L
        )
        refresh()
    }

    override suspend fun update(d: DDayModel) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.dDayQueries.update(
            d.title, d.note, d.dday, d.category,
            if (d.isDone) 1L else 0L, now, d.completedAt,
            if (d.isLocked) 1L else 0L, d.id
        )
        refresh()
    }

    override suspend fun updateRaw(d: DDayModel) = withContext(Dispatchers.IO) {
        db.dDayQueries.insert(
            d.id, d.title, d.note, d.dday, d.category,
            if (d.isDone) 1L else 0L, d.createdAt, d.updatedAt, d.completedAt,
            if (d.isLocked) 1L else 0L
        )
        refresh()
    }

    override suspend fun delete(d: DDayModel) = withContext(Dispatchers.IO) {
        db.dDayQueries.deleteById(d.id)
        db.deletedLogQueries.insertLog(d.id, "dday", System.currentTimeMillis())
        refresh()
    }

    override suspend fun deleteByIds(ids: List<Long>) = withContext(Dispatchers.IO) {
        ids.forEach {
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
