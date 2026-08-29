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

    override suspend fun insert(name: String) = withContext(Dispatchers.IO) {
        db.categoryQueries.insert(name.take(6), System.currentTimeMillis())
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        db.categoryQueries.delete(name)
    }
}
