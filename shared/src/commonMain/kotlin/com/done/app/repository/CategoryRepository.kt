package com.done.app.repository

import com.done.app.model.CategoryModel
import kotlinx.coroutines.flow.Flow

interface CategoryRepository {
    fun getAllFlow(): Flow<List<CategoryModel>>
    suspend fun insert(name: String)
    suspend fun delete(name: String)
}
