package com.done.app.model

data class MemoModel(
    val id: Long = System.currentTimeMillis(),
    val body: String = "",
    val category: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isLocked: Boolean = false
) {
    val preview: String get() = if (body.length > 20) body.take(20) + "…" else body
}
