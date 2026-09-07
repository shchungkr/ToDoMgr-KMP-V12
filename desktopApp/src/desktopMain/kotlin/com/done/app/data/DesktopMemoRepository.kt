package com.done.app.data

import com.done.app.model.MemoModel
import com.done.app.repository.MemoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

class DesktopMemoRepository(private val db: com.done.app.db.AppDatabase) : MemoRepository {

    private val _flow = MutableStateFlow<List<MemoModel>>(emptyList())

    init { refreshSync() }

    /** 초기 로드용 동기 refresh (init에서 호출) */
    private fun refreshSync() {
        _flow.value = db.memoQueries.selectAll().executeAsList().map { mapRow(it) }
    }

    /** DB 변경 후 호출 - IO에서 읽어 Main에서 갱신 */
    private suspend fun refresh() {
        val list = withContext(Dispatchers.IO) {
            db.memoQueries.selectAll().executeAsList().map { mapRow(it) }
        }
        withContext(Dispatchers.Main) { _flow.value = list }
    }

    private fun mapRow(r: com.done.app.db.Memos) = MemoModel(
        id = r.id, body = r.body, category = r.category,
        createdAt = r.createdAt, updatedAt = r.updatedAt,
        isLocked = r.isLocked != 0L
    )

    override fun getAllFlow(): Flow<List<MemoModel>> = _flow

    override suspend fun getAll(): List<MemoModel> = withContext(Dispatchers.IO) {
        db.memoQueries.selectAll().executeAsList().map { mapRow(it) }
    }

    override suspend fun getById(id: Long): MemoModel? = withContext(Dispatchers.IO) {
        db.memoQueries.selectById(id).executeAsOneOrNull()?.let { mapRow(it) }
    }

    override suspend fun insert(m: MemoModel) {
        withContext(Dispatchers.IO) {
            db.memoQueries.insert(m.id, m.body, m.category, m.createdAt, m.updatedAt, if (m.isLocked) 1L else 0L)
        }
        refresh()
    }

    override suspend fun update(m: MemoModel) {
        val now = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            db.memoQueries.insert(m.id, m.body, m.category, m.createdAt, now, if (m.isLocked) 1L else 0L)
        }
        refresh()
    }

    suspend fun updateRaw(m: MemoModel) {
        withContext(Dispatchers.IO) {
            db.memoQueries.insert(m.id, m.body, m.category, m.createdAt, m.updatedAt, if (m.isLocked) 1L else 0L)
        }
        refresh()
    }

    override suspend fun deleteById(id: Long) {
        withContext(Dispatchers.IO) {
            db.memoQueries.deleteById(id)
            db.deletedLogQueries.insertLog(id, "memo", System.currentTimeMillis())
        }
        refresh()
    }
    suspend fun clearCategory(cat: String) = withContext(Dispatchers.IO) {
        db.memoQueries.clearCategory(cat)
        refresh()
    }

}
