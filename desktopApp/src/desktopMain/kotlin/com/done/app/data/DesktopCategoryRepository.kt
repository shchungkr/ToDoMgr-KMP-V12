package com.done.app.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.done.app.db.AppDatabase
import com.done.app.model.CategoryModel
import com.done.app.repository.CategoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class DesktopCategoryRepository(private val db: AppDatabase) : CategoryRepository {

    override fun getAllFlow(): Flow<List<CategoryModel>> =
        db.categoryQueries.selectAll().asFlow().mapToList(Dispatchers.IO).map { rows ->
            rows.map { CategoryModel(name = it.name, createdAt = it.createdAt) }
        }

    suspend fun getAll(): List<com.done.app.model.CategoryModel> = withContext(Dispatchers.IO) {
        db.categoryQueries.selectAll().executeAsList()
            .map { com.done.app.model.CategoryModel(it.name, it.createdAt) }
    }

    companion object {
        /** 카테고리 삭제 기록용 id: 이름으로 만든 음수 값 (할일 등 다른 항목 id 와 겹치지 않음, 안드로이드와 같은 계산) */
        fun catKey(name: String): Long = -1L - (name.trim().hashCode().toLong() and 0xffffffffL)
    }

    /** 추가 — 예전에 지운 같은 이름이면 삭제 기록도 지움 (다시 만든 것이 동기화로 지워지지 않도록) */
    override suspend fun insert(name: String) = withContext(Dispatchers.IO) {
        val n = name.take(6)
        db.categoryQueries.insert(n, System.currentTimeMillis())
        db.deletedLogQueries.deleteLog(catKey(n))
    }

    /** 삭제 — 삭제 기록을 남겨 다른 기기에서도 지워지고, 동기화로 되살아나지 않게 함 (7일 보관) */
    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        db.categoryQueries.delete(name)
        db.deletedLogQueries.insertLog(catKey(name), "category", System.currentTimeMillis())
    }
}
