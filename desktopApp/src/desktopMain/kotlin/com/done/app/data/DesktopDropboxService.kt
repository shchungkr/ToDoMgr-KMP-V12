package com.done.app.data

import com.done.app.model.*
import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.WriteMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class DesktopDropboxService(private val tokenFile: File) {

    companion object {
        const val APP_KEY = "zfz6aqv4s503c4b"
        const val FILE_PATH = "/done-tasks.json"
    }

    private val config = DbxRequestConfig.newBuilder("DONE-TaskManager/1.0-Desktop").build()
    private var client: DbxClientV2? = null

    // 저장된 토큰으로 초기화
    fun initFromSavedToken(): Boolean {
        if (!tokenFile.exists()) return false
        return try {
            val serialized = tokenFile.readText().trim()
            val credential = DbxCredential.Reader.readFully(serialized)
            client = DbxClientV2(config, credential)
            true
        } catch (e: Exception) {
            tokenFile.delete()
            false
        }
    }

    // 토큰 저장 (OAuth 완료 후 호출)
    fun saveToken(serializedCredential: String) {
        tokenFile.parentFile?.mkdirs()
        tokenFile.writeText(serializedCredential)
        val credential = DbxCredential.Reader.readFully(serializedCredential)
        client = DbxClientV2(config, credential)
    }

    fun isInitialized() = client != null

    fun logout() {
        client = null
        tokenFile.delete()
    }

    suspend fun getAccountEmail(): String? = withContext(Dispatchers.IO) {
        runCatching { client?.users()?.currentAccount?.email }.getOrNull()
    }

    suspend fun uploadJson(json: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val input = ByteArrayInputStream(json.toByteArray(Charsets.UTF_8))
            client?.files()?.uploadBuilder(FILE_PATH)
                ?.withMode(WriteMode.OVERWRITE)?.uploadAndFinish(input)
            true
        }.getOrDefault(false)
    }

    suspend fun downloadJson(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val out = ByteArrayOutputStream()
            client?.files()?.downloadBuilder(FILE_PATH)?.download(out)
            out.toString("UTF-8")
        }.getOrNull()
    }

    /** 로컬 파일을 드롭박스에 업로드. 150MB 이하는 단순 업로드, 초과 시 청크 업로드 */
    suspend fun uploadFile(localFile: java.io.File, dropboxPath: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val cli = client ?: return@withContext false
                val fileSize = localFile.length()
                val CHUNK = 128L * 1024 * 1024  // 128MB 단위로 청크

                if (fileSize <= 150L * 1024 * 1024) {
                    // 단순 업로드 (150MB 이하)
                    localFile.inputStream().use { input ->
                        cli.files().uploadBuilder(dropboxPath)
                            .withMode(WriteMode.OVERWRITE).uploadAndFinish(input)
                    }
                } else {
                    // 청크 업로드 세션 (150MB 초과)
                    val buffer = ByteArray(CHUNK.toInt())
                    localFile.inputStream().use { input ->
                        // 첫 청크 → 세션 시작
                        val firstRead = input.readNBytes(buffer, 0, CHUNK.toInt())
                        val session = cli.files().uploadSessionStart()
                            .uploadAndFinish(
                                ByteArrayInputStream(buffer, 0, firstRead),
                                firstRead.toLong()
                            )
                        var uploaded = firstRead.toLong()

                        // 중간 청크
                        while (uploaded < fileSize - CHUNK) {
                            val read = input.readNBytes(buffer, 0, CHUNK.toInt())
                            val cursor = com.dropbox.core.v2.files.UploadSessionCursor(
                                session.sessionId, uploaded)
                            cli.files().uploadSessionAppendV2(cursor)
                                .uploadAndFinish(
                                    ByteArrayInputStream(buffer, 0, read),
                                    read.toLong()
                                )
                            uploaded += read
                        }

                        // 마지막 청크 → 세션 종료
                        val remaining = (fileSize - uploaded).toInt()
                        val lastRead = input.readNBytes(buffer, 0, remaining)
                        val cursor = com.dropbox.core.v2.files.UploadSessionCursor(
                            session.sessionId, uploaded)
                        val commitInfo = com.dropbox.core.v2.files.CommitInfo.newBuilder(dropboxPath)
                            .withMode(WriteMode.OVERWRITE).build()
                        cli.files().uploadSessionFinish(cursor, commitInfo)
                            .uploadAndFinish(
                                ByteArrayInputStream(buffer, 0, lastRead),
                                lastRead.toLong()
                            )
                    }
                }
                true
            }.getOrDefault(false)
        }

    /** 드롭박스 파일을 로컬에 다운로드 */
    suspend fun downloadFile(dropboxPath: String, destFile: java.io.File): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                destFile.parentFile?.mkdirs()
                destFile.outputStream().use { out ->
                    client?.files()?.downloadBuilder(dropboxPath)?.download(out)
                }
                true
            }.getOrDefault(false)
        }

    /** 드롭박스 파일 삭제 */
    suspend fun deleteFile(dropboxPath: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                client?.files()?.deleteV2(dropboxPath)
                true
            }.getOrDefault(false)
        }

    fun toJson(
        tasks: List<TaskModel>,
        checklists: List<ChecklistModel>,
        items: List<ChecklistItemModel>,
        cats: List<CategoryModel>,
        deletedLogs: List<Triple<Long, String, Long>>,
        ddays: List<com.done.app.model.DDayModel> = emptyList(),
        attachments: List<com.done.app.model.AttachmentModel> = emptyList(),
        memos: List<com.done.app.model.MemoModel> = emptyList(),
        topKey: String = "",
        topUpdatedAt: Long = 0L
    ): String = JSONObject().apply {
        put("tasks", JSONArray(tasks.map { t -> JSONObject().apply {
            put("id", t.id); put("title", t.title); put("note", t.note)
            put("dueDate", t.dueDate ?: ""); put("dueTime", t.dueTime ?: "")
            put("category", t.category ?: ""); put("repeat", t.repeat.name)
            put("repeatDays", t.repeatDays); put("repeatEndDate", t.repeatEndDate ?: "")
            put("isDone", t.isDone); put("createdAt", t.createdAt); put("updatedAt", t.updatedAt)
            put("isLocked", t.isLocked)
            put("showInCalendar", t.showInCalendar)
            put("repeatGroupId", t.repeatGroupId ?: JSONObject.NULL)
            t.completedAt?.let { put("completedAt", it) }
            t.startDate?.let { put("startDate", it) }
            t.googleEventId?.let { put("googleEventId", it) }
        }}))
        put("checklists", JSONArray(checklists.map { c -> JSONObject().apply {
            put("id", c.id); put("title", c.title); put("note", c.note)
            put("dueDate", c.dueDate ?: ""); put("category", c.category ?: "")
            put("repeat", c.repeat.name); put("isDone", c.isDone); put("createdAt", c.createdAt)
            put("updatedAt", c.updatedAt)
            put("isLocked", c.isLocked)
            put("repeatNextWeek", c.repeatNextWeek)
            put("showInCalendar", c.showInCalendar)
            c.dueTime?.let { put("dueTime", it) }
            put("repeatGroupId", c.repeatGroupId ?: JSONObject.NULL)
            c.completedAt?.let { put("completedAt", it) }
            c.startDate?.let { put("startDate", it) }
        }}))
        put("items", JSONArray(items.map { i -> JSONObject().apply {
            put("id", i.id); put("checklistId", i.checklistId)
            put("title", i.title); put("isDone", i.isDone); put("order", i.order)
            i.memo?.let { put("memo", it) }
        }}))
        put("ddays", JSONArray(ddays.map { d -> JSONObject().apply {
            put("id", d.id); put("title", d.title); put("note", d.note)
            put("dday", d.dday); put("category", d.category ?: "")
            put("isDone", d.isDone); put("createdAt", d.createdAt)
            put("updatedAt", d.updatedAt)
            put("isLocked", d.isLocked)
            d.completedAt?.let { put("completedAt", it) }
            if (d.isEvent) {
                put("isEvent", true); put("startDate", d.startDate ?: ""); put("startTime", d.startTime ?: "")
                put("endTime", d.endTime ?: ""); put("googleEventId", d.googleEventId ?: "")
                d.timeZone?.let { put("timeZone", it) }
            }
        }}))
        put("memos", JSONArray(memos.map { m -> JSONObject().apply {
            put("id", m.id); put("body", m.body)
            put("category", m.category ?: "")
            put("createdAt", m.createdAt); put("updatedAt", m.updatedAt)
            put("isLocked", m.isLocked)
        }}))
        put("categories", JSONArray(cats.map { it.name }))
        put("deleted_ids", JSONArray(deletedLogs.map { d -> JSONObject().apply {
            put("id", d.first); put("type", d.second); put("deletedAt", d.third)
        }}))
        put("attachments", JSONArray(attachments.filter { it.isDone }.map { a -> JSONObject().apply {
            put("id", a.id); put("ownerType", a.ownerType); put("ownerId", a.ownerId)
            put("fileName", a.fileName); put("dropboxPath", a.dropboxPath ?: "")
            put("mimeType", a.mimeType); put("fileSize", a.fileSize)
            put("createdAt", a.createdAt)
        }}))
        put("topKey", topKey)
        put("topUpdatedAt", topUpdatedAt)
        put("savedAt", System.currentTimeMillis())
    }.toString()
}
