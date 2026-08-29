package com.done.app.model

data class CategoryModel(
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)
