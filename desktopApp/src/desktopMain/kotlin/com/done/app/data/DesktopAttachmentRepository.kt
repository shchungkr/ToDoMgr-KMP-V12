package com.done.app.data

import com.done.app.db.AppDatabase
import com.done.app.model.AttachmentModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DesktopAttachmentRepository(
    private val db: AppDatabase,
    internal val attachDir: File   // appDir/attachments
) {
    init { attachDir.mkdirs() }

    private fun map(row: com.done.app.db.Attachments) = AttachmentModel(
        id          = row.id,
        ownerType   = row.ownerType,
        ownerId     = row.ownerId,
        fileName    = row.fileName,
        localPath   = row.localPath,
        dropboxPath = row.dropboxPath,
        mimeType    = row.mimeType,
        fileSize    = row.fileSize,
        uploadState = row.uploadState,
        createdAt   = row.createdAt
    )

    suspend fun getByOwner(ownerType: String, ownerId: Long): List<AttachmentModel> =
        withContext(Dispatchers.IO) {
            db.attachmentQueries.selectByOwner(ownerType, ownerId).executeAsList().map { map(it) }
        }

    suspend fun getPending(): List<AttachmentModel> =
        withContext(Dispatchers.IO) {
            db.attachmentQueries.selectPending().executeAsList().map { map(it) }
        }

    /** 파일을 앱 전용 폴더로 복사 (DB insert는 하지 않음 - 저장 시 confirmPendingAdd 호출 필요) */
    suspend fun addAttachment(ownerType: String, ownerId: Long, srcFile: File,
                              maxBytes: Long = com.done.app.model.MAX_ATTACHMENT_BYTES): AttachmentModel? =
        withContext(Dispatchers.IO) {
            if (srcFile.length() > maxBytes) return@withContext null
            val id  = UUID.randomUUID().toString()
            // ID별 하위 디렉토리에 원본 파일명 그대로 저장 (충돌 방지 + 원본 파일명 보존)
            val ownerDir = File(attachDir, "${ownerType}_${ownerId}_${id}").also { it.mkdirs() }
            val dst = File(ownerDir, srcFile.name)
            srcFile.copyTo(dst, overwrite = true)
            val mime = guessMime(srcFile.extension.ifBlank { "bin" })
            AttachmentModel(
                id = id, ownerType = ownerType, ownerId = ownerId,
                fileName = srcFile.name, localPath = dst.absolutePath,
                dropboxPath = null, mimeType = mime,
                fileSize = dst.length(), uploadState = "pending",
                createdAt = System.currentTimeMillis()
            )
            // DB insert는 하지 않음 - 패널 저장 시 confirmPendingAdd()로 확정
        }

    /** 패널 저장 시 호출 - pending 추가 항목을 실제 DB에 등록 */
    suspend fun confirmPendingAdd(model: AttachmentModel) = withContext(Dispatchers.IO) {
        db.attachmentQueries.insert(
            model.id, model.ownerType, model.ownerId, model.fileName,
            model.localPath, model.dropboxPath, model.mimeType,
            model.fileSize, model.uploadState, model.createdAt
        )
    }

    /** 패널 취소 시 호출 - 디스크에 복사된 파일과 빈 디렉토리 제거 (DB에는 들어간 적 없음) */
    suspend fun discardPendingAdd(model: AttachmentModel) = withContext(Dispatchers.IO) {
        val f = File(model.localPath)
        f.delete()
        f.parentFile?.let { dir -> if (dir.isDirectory && dir.listFiles()?.isEmpty() == true) dir.delete() }
    }

    suspend fun markDone(id: String, dropboxPath: String) = withContext(Dispatchers.IO) {
        db.attachmentQueries.updateDropboxPath(dropboxPath, id)
    }

    suspend fun markError(id: String) = withContext(Dispatchers.IO) {
        db.attachmentQueries.updateUploadState("error", id)
    }

    suspend fun markUploading(id: String) = withContext(Dispatchers.IO) {
        db.attachmentQueries.updateUploadState("uploading", id)
    }

    suspend fun delete(id: String, dropbox: com.done.app.data.DesktopDropboxService? = null) =
        withContext(Dispatchers.IO) {
            val row = db.attachmentQueries.selectById(id).executeAsOneOrNull()
            // 로컬 파일 삭제 + 빈 디렉토리 정리
            row?.localPath?.let { path ->
                val f = File(path)
                f.delete()
                f.parentFile?.let { dir -> if (dir.isDirectory && dir.listFiles()?.isEmpty() == true) dir.delete() }
            }
            // 드롭박스 파일 삭제 (업로드 완료된 경우)
            if (dropbox != null && !row?.dropboxPath.isNullOrBlank()) {
                runCatching { dropbox.deleteFile(row!!.dropboxPath!!) }
            }
            db.attachmentQueries.delete(id)
        }

    suspend fun deleteByOwner(ownerType: String, ownerId: Long,
                              dropbox: com.done.app.data.DesktopDropboxService? = null) =
        withContext(Dispatchers.IO) {
            val list = getByOwner(ownerType, ownerId)
            list.forEach { att ->
                val f = File(att.localPath)
                f.delete()
                f.parentFile?.let { dir -> if (dir.isDirectory && dir.listFiles()?.isEmpty() == true) dir.delete() }
                if (dropbox != null && !att.dropboxPath.isNullOrBlank()) {
                    runCatching { dropbox.deleteFile(att.dropboxPath!!) }
                }
            }
            db.attachmentQueries.deleteByOwner(ownerType, ownerId)
        }

    /** 드롭박스에서 받은 첨부파일 메타를 로컬 DB에 upsert (동기화용) */
    suspend fun upsertFromRemote(model: AttachmentModel) = withContext(Dispatchers.IO) {
        db.attachmentQueries.insert(
            model.id, model.ownerType, model.ownerId, model.fileName,
            model.localPath, model.dropboxPath, model.mimeType,
            model.fileSize, model.uploadState, model.createdAt
        )
    }

    private fun guessMime(ext: String) = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png"  -> "image/png"
        "gif"  -> "image/gif"
        "pdf"  -> "application/pdf"
        "txt"  -> "text/plain"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "zip"  -> "application/zip"
        else   -> "application/octet-stream"
    }
}
