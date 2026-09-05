package com.done.app.model

data class AttachmentModel(
    val id: String,           // UUID
    val ownerType: String,    // "task" | "checklist"
    val ownerId: Long,
    val fileName: String,     // 원본 표시용 파일명
    val localPath: String,    // 로컬 저장 경로
    val dropboxPath: String?, // 업로드 완료 후 채워짐
    val mimeType: String,
    val fileSize: Long,
    val uploadState: String,  // pending | uploading | done | error
    val createdAt: Long
) {
    val isPending get() = uploadState == "pending" || uploadState == "error"
    val isDone    get() = uploadState == "done"
}

const val MAX_ATTACHMENT_BYTES = 30L * 1024 * 1024  // 30 MB
