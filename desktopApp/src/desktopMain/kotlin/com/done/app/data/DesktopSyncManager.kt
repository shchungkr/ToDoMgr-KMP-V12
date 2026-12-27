package com.done.app.data

import com.done.app.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

enum class SyncState { IDLE, PENDING, SYNCING, SUCCESS, FAILED }

class DesktopSyncManager(
    val dropbox: DesktopDropboxService,
    private val taskRepo: DesktopTaskRepository,
    private val checklistRepo: DesktopChecklistRepository,
    private val categoryRepo: DesktopCategoryRepository,
    private val ddayRepo: DesktopDDayRepository,
    val memoRepo: DesktopMemoRepository? = null,
    val attachmentRepo: DesktopAttachmentRepository? = null,
    private val repeatSettings: DesktopRepeatSettings? = null
) {
    /** 휴지통 (설정되면 Dropbox JSON 의 trash / trash_removed 로 기기 간 동기화) */
    var trashStore: TrashStore? = null

    internal val _syncState = MutableStateFlow(SyncState.IDLE)
    val syncState: StateFlow<SyncState> = _syncState

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var debounceJob: Job? = null
    private var retryJob: Job? = null

    // ── 자동 업로드 안전망 ─────────────────────────────────────
    // 화면마다 notifyChanged() 를 부르지만 빠진 경로(알림·팝업에서 완료, 메모 등)가 있으면
    // 업로드 버튼을 눌러야 올라가던 문제 → DB 내용이 바뀌면 여기서 한 번 더 업로드 예약.
    // Dropbox 에서 받아 저장하는 중/직후(2.5초)의 변경은 내 변경이 아니므로 무시.
    @Volatile private var remoteBusy = false
    @Volatile private var remoteDoneAt = 0L
    private var watchJob: Job? = null

    fun startAutoWatch() {
        if (watchJob != null) return
        watchJob = managerScope.launch {
            var first = true
            combine(taskRepo.getAllFlow(), checklistRepo.getAllFlow(), checklistRepo.getAllItemsFlow(), ddayRepo.getAllFlow(),
                memoRepo?.getAllFlow() ?: flowOf(emptyList<MemoModel>())) { a, b, c, d, e -> listOf(a.hashCode(), b.hashCode(), c.hashCode(), d.hashCode(), e.hashCode()) }
                .distinctUntilChanged()
                .collect {
                    if (first) { first = false; return@collect }
                    if (remoteBusy || System.currentTimeMillis() - remoteDoneAt < 2500L) return@collect
                    notifyChanged()
                }
        }
    }
    // 다운로드/업로드 동시 실행 방지 (겹쳐 실행 시 항목 삭제-재삽입이 레이스되어 중복 발생 방지)
    private val syncMutex = Mutex()

    // 변경사항 발생 시 호출 → 3초 디바운스 후 자동 업로드
    /** "캘린더에 표시"를 켠 할일·체크리스트를 구글 캘린더에 반영 (바뀐 것만, 연결돼 있을 때만) */
    fun mirrorCalendar() {
        managerScope.launch { runCatching { GcalMirror.sync(taskRepo, checklistRepo) } }
    }

    // 올리지 못한 변경 표시 (강제 종료·업로드 실패 → 다음 실행 때 받은 뒤 올림). Main 의 pending_upload 와 같은 값
    private val pendPrefs = java.util.prefs.Preferences.userRoot().node("com/done/todomgr/repeat")
    private fun setPending(v: Boolean) = runCatching { pendPrefs.putBoolean("pending_upload", v) }

    fun notifyChanged(scope: CoroutineScope? = null) {
        setPending(true)
        _syncState.value = SyncState.PENDING
        retryJob?.cancel()          // 새 변경이 생기면 이전 재시도는 취소 (이번 업로드가 대신함)
        debounceJob?.cancel()
        debounceJob = managerScope.launch {
            delay(3000L)
            mirrorCalendar()   // "캘린더에 표시"를 켠 할일·체크리스트를 구글 캘린더에 반영
            if (dropbox.isInitialized()) {
                _syncState.value = SyncState.SYNCING
                val ok = pushMerged()
                _syncState.value = if (ok) SyncState.SUCCESS else SyncState.FAILED
                if (!ok) startRetry()
                if (ok) {
                    delay(2000L)
                    if (_syncState.value == SyncState.SUCCESS) _syncState.value = SyncState.IDLE
                }
            } else {
                _syncState.value = SyncState.IDLE
            }
        }
    }


    /**
     * 자동 업로드는 "받아서 합친 뒤 올리기".
     * 그냥 올리면 그사이 다른 기기가 올린 변경을 이 기기의 오래된 내용으로 덮어써 버릴 수 있음
     * (예: 휴대폰에서 바꾼 항목이 PC 자동 업로드에 덮여 Dropbox 에서 사라짐).
     * 받기는 수정 시각이 더 최근인 쪽을 남기므로 이 기기에서 방금 바꾼 내용은 그대로 유지됨.
     */
    /** 못 올린 변경이 있을 때만 받아서 합친 뒤 올림 (5분 주기 안전망 용). 올릴 게 없으면 true */
    suspend fun uploadIfPending(): Boolean =
        if (!pendPrefs.getBoolean("pending_upload", false)) true else pushMerged()

    private suspend fun pushMerged(): Boolean = syncMutex.withLock {
        if (runCatching { syncFromDropboxLocked() }.getOrDefault(false)) lastDownloadTime = System.currentTimeMillis()
        syncToDropboxLocked()
    }

    /** 업로드 실패 시(네트워크 끊김·절전 복귀 등) 1분 → 2분 → 5분 간격으로 재시도. 성공하거나 새 변경이 생기면 중단 */
    private fun startRetry() {
        retryJob?.cancel()
        retryJob = managerScope.launch {
            var wait = 60_000L
            while (true) {
                delay(wait)
                wait = (wait * 2).coerceAtMost(5 * 60_000L)
                if (!dropbox.isInitialized()) continue
                _syncState.value = SyncState.SYNCING
                val ok = pushMerged()
                _syncState.value = if (ok) SyncState.SUCCESS else SyncState.FAILED
                if (ok) {
                    delay(2000L)
                    if (_syncState.value == SyncState.SUCCESS) _syncState.value = SyncState.IDLE
                    break
                }
            }
        }
    }

    internal var lastDownloadTime = 0L
    private val downloadCooldownMs = 60_000L  // 1분 쿨다운

    // 쿨다운 적용 다운로드 (메뉴 클릭 시 사용)
    suspend fun syncFromDropboxIfNeeded(): Boolean {
        val ok = syncMutex.withLock {
            val now = System.currentTimeMillis()
            if (now - lastDownloadTime < downloadCooldownMs) return@withLock false
            val r = syncFromDropboxLocked()
            if (r) lastDownloadTime = now
            r
        }
        // 화면 전환·창 복귀 때 올리기: 아직 못 올린 변경이 있고 업로드가 예약돼 있지 않으면 3초 뒤 업로드 예약
        if (pendPrefs.getBoolean("pending_upload", false) && debounceJob?.isActive != true) notifyChanged()
        return ok
    }

    /**
     * F5 / Ctrl+R (⌘R): 받기는 항상(1분 제한 없음), 올리기는 못 올린 변경이 있을 때만.
     * 바뀐 게 없으면 Dropbox 파일을 건드리지 않음. 이미 동기화 중이면 false
     */
    suspend fun syncNow(): Boolean {
        if (_syncState.value == SyncState.SYNCING) return false
        val pending = pendPrefs.getBoolean("pending_upload", false)
        if (pending) { debounceJob?.cancel(); retryJob?.cancel() }   // 예약된 업로드를 지금 바로 처리
        _syncState.value = SyncState.SYNCING
        val ok = syncMutex.withLock {
            val down = runCatching { syncFromDropboxLocked() }.getOrDefault(false)
            if (down) lastDownloadTime = System.currentTimeMillis()
            if (pendPrefs.getBoolean("pending_upload", false)) syncToDropboxLocked() else down
        }
        _syncState.value = if (ok) SyncState.SUCCESS else SyncState.FAILED
        if (!ok && pending) startRetry()   // 올리기 실패만 재시도
        managerScope.launch {
            delay(2000L)
            if (_syncState.value == SyncState.SUCCESS) _syncState.value = SyncState.IDLE
        }
        return ok
    }

    suspend fun syncToDropbox(): Boolean = syncMutex.withLock { syncToDropboxLocked() }

    suspend fun syncToDropboxLocked(): Boolean =
        syncToDropboxLockedInner().also { if (it) setPending(false) }

    private suspend fun syncToDropboxLockedInner(): Boolean = withContext(Dispatchers.IO) {
        if (!dropbox.isInitialized()) return@withContext false
        runCatching {
            syncAttachments()
            val tasks       = taskRepo.getAll()
            val cls         = checklistRepo.getAll()
            val items       = cls.flatMap { checklistRepo.getItems(it.id) }
            val cats        = categoryRepo.getAll()
            val deletedLogs = db().deletedLogQueries.selectAllLogs().executeAsList()
                .map { Triple(it.id, it.type, it.deletedAt) }
            val ddayList    = ddayRepo.getAllFlow().first()
            val memoList    = memoRepo?.getAll() ?: emptyList()
            val allAttachments = if (attachmentRepo != null)
                db().attachmentQueries.selectAll().executeAsList().map { a ->
                    com.done.app.model.AttachmentModel(
                        id = a.id, ownerType = a.ownerType, ownerId = a.ownerId,
                        fileName = a.fileName, localPath = a.localPath,
                        dropboxPath = a.dropboxPath, mimeType = a.mimeType,
                        fileSize = a.fileSize, uploadState = a.uploadState,
                        createdAt = a.createdAt
                    )
                } else emptyList()
            trashStore?.purgeExpired()
            val baseJson = dropbox.toJson(
                tasks, cls, items, cats, deletedLogs, ddayList, allAttachments, memoList,
                topKey = repeatSettings?.getTopKey() ?: "",
                topUpdatedAt = repeatSettings?.getTopUpdatedAt() ?: 0L)
            val outJson = trashStore?.let { ts ->
                JSONObject(baseJson).apply {
                    put("trash", ts.exportEntries()); put("trash_removed", ts.exportRemoved())
                }.toString()
            } ?: baseJson
            val ok = dropbox.uploadJson(outJson)
            if (ok) {
                val expiry = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                db().deletedLogQueries.deleteOlderThan(expiry)
            }
            ok
        }.getOrDefault(false)
    }

    suspend fun syncFromDropbox(): Boolean = syncMutex.withLock { syncFromDropboxLocked() }

    suspend fun syncFromDropboxLocked(): Boolean {
        remoteBusy = true
        try { return syncFromDropboxLockedInner() }
        finally { remoteDoneAt = System.currentTimeMillis(); remoteBusy = false }
    }

    private suspend fun syncFromDropboxLockedInner(): Boolean = withContext(Dispatchers.IO) {
        if (!dropbox.isInitialized()) return@withContext false
        runCatching {
            val json = dropbox.downloadJson() ?: return@withContext true
            needItemPush = false
            parseAndSave(json)
            if (needItemPush) { needItemPush = false; syncToDropboxLocked() }
            true
        }.onFailure { it.printStackTrace() }.getOrDefault(false)
    }

    suspend fun autoUpload() {
        if (!dropbox.isInitialized()) return
        withContext(Dispatchers.IO) { runCatching { syncToDropbox() } }
    }

    private fun db() = taskRepo.db   // AppDatabase 접근

    /** 대기 중인 첨부파일을 드롭박스에 업로드 */
    suspend fun syncAttachments(): Int {
        val repo = attachmentRepo ?: return 0
        if (!dropbox.isInitialized()) return 0
        var uploaded = 0
        repo.getPending().forEach { att ->
            val localFile = java.io.File(att.localPath)
            if (!localFile.exists()) { repo.markError(att.id); return@forEach }
            val dbxPath = "/ToDoMgr/attachments/${att.ownerType}_${att.ownerId}_${att.id}.${localFile.extension}"
            repo.markUploading(att.id)
            val ok = dropbox.uploadFile(localFile, dbxPath)
            if (ok) { repo.markDone(att.id, dbxPath); uploaded++ }
            else repo.markError(att.id)
        }
        return uploaded
    }

    /** 드롭박스에서 첨부파일 다운로드 (dropboxPath 있고 로컬에 없는 것) */
    suspend fun downloadMissingAttachments() {
        val repo = attachmentRepo ?: return
        if (!dropbox.isInitialized()) return
        // done 상태이지만 로컬 파일 없는 것만 다운로드
        repo.getPending().filter { it.dropboxPath != null }.forEach { att ->
            val localFile = java.io.File(att.localPath)
            if (!localFile.exists() && att.dropboxPath != null) {
                dropbox.downloadFile(att.dropboxPath!!, localFile)
            }
        }
    }

    /** 다운로드 뒤 이 기기 하위 항목을 다시 올려야 하는지 */
    @Volatile private var needItemPush = false

    private suspend fun parseAndSave(jsonStr: String) {
        val root = JSONObject(jsonStr)

        // ── 카테고리
        root.optJSONArray("categories")?.let { arr ->
            val remoteCategories = (0 until arr.length())
                .mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
            // 삭제된 카테고리(이 기기 기록 + 받은 기록)는 다시 넣지 않음 — 지운 카테고리가 되살아나는 문제 방지
            val catTomb = db().deletedLogQueries.selectAllLogs().executeAsList()
                .filter { it.type == "category" }.map { it.id }.toMutableSet()
            root.optJSONArray("deleted_ids")?.let { d ->
                for (i in 0 until d.length()) d.optJSONObject(i)?.takeIf { it.optString("type") == "category" }
                    ?.let { catTomb += it.optLong("id") }
            }
            val catUsed = (taskRepo.getAll().mapNotNull { it.category } +
                checklistRepo.getAll().mapNotNull { it.category } +
                ddayRepo.getAll().mapNotNull { it.category } +
                (memoRepo?.getAll() ?: emptyList()).mapNotNull { it.category }).toSet()
            // 신규 카테고리 insert (삭제 기록에 있는 건 제외)
            remoteCategories.filter { DesktopCategoryRepository.catKey(it) !in catTomb }
                .forEach { categoryRepo.insert(it) }
            // 다른 기기에서 지운 카테고리: 여기서도 지움 (이 기기에서 아직 쓰는 건 유지)
            categoryRepo.getAll().map { it.name }
                .filter { DesktopCategoryRepository.catKey(it) in catTomb && it !in catUsed }
                .forEach { categoryRepo.delete(it) }
            // remote categories가 비어있으면 삭제 로직 스킵 (업로드 실패 시 빈 배열 방지)
            if (remoteCategories.isNotEmpty()) {
                val localCategories = categoryRepo.getAll().map { it.name }.toSet()
                val toDelete = localCategories - remoteCategories
                if (toDelete.isNotEmpty()) {
                    // 이 기기에서 아직 쓰는 카테고리는 지우지 않고 유지 (다음 업로드 때 목록에 다시 올라감)
                    val used = (taskRepo.getAll().mapNotNull { it.category } +
                        checklistRepo.getAll().mapNotNull { it.category } +
                        ddayRepo.getAll().mapNotNull { it.category } +
                        (memoRepo?.getAll() ?: emptyList()).mapNotNull { it.category }).toSet()
                    toDelete.filter { it !in used }.forEach { cat -> categoryRepo.delete(cat) }
                }
            }
        }

        // ── 휴지통 (다른 기기에서 삭제한 항목 합치기)
        trashStore?.mergeRemote(root.optJSONArray("trash"), root.optJSONArray("trash_removed"))

        // ── 삭제 로그 처리 먼저
        root.optJSONArray("deleted_ids")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id        = o.getLong("id")
                val type      = o.getString("type")
                val deletedAt = o.optLong("deletedAt", 0L)
                // 삭제가 이김: 상대 기기에서 지웠으면 이쪽에서 나중에 고쳤더라도 지움 (되살리려면 휴지통 복구)
                // 받은 삭제 기록도 내 기록에 남겨 다음 업로드로 계속 전파 + 재삽입 차단 (원래 삭제 시각 기준 7일 뒤 만료)
                db().deletedLogQueries.insertLog(id, type, if (deletedAt > 0) deletedAt else System.currentTimeMillis())
                when (type) {
                    "task" -> {
                        val local = taskRepo.getById(id)
                        if (local != null) taskRepo.deleteById(id)
                    }
                    "checklist" -> {
                        val local = checklistRepo.getById(id)
                        if (local != null) checklistRepo.deleteById(id)
                    }
                    "dday" -> {
                        val local = ddayRepo.getById(id)
                        if (local != null) ddayRepo.deleteByIds(listOf(id))
                    }
                    "memo" -> {
                        val local = memoRepo?.getById(id)
                        if (local != null) memoRepo?.deleteById(id)
                    }
                }
            }
        }

        // 로컬 삭제 로그 (내가 삭제한 것은 상대방에서 온 insert를 막음)
        val myDeletedIds = db().deletedLogQueries.selectAllLogs().executeAsList().map { it.id }.toSet()

        // ── 할일 upsert
        root.optJSONArray("tasks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val remoteId        = o.getLong("id")
                val remoteUpdatedAt = o.optLong("updatedAt", 0L)
                if (remoteId in myDeletedIds) continue

                val remote = TaskModel(
                    id            = remoteId,
                    title         = o.getString("title"),
                    note          = o.optString("note", ""),
                    dueDate       = o.optString("dueDate", "").takeIf { it.isNotBlank() },
                    dueTime       = o.optString("dueTime", "").takeIf { it.isNotBlank() },
                    category      = o.optString("category", "").takeIf { it.isNotBlank() },
                    repeat        = runCatching {
                                        RepeatType.valueOf(o.optString("repeat", "NONE"))
                                    }.getOrDefault(RepeatType.NONE),
                    repeatDays    = o.optString("repeatDays", ""),
                    repeatEndDate = o.optString("repeatEndDate", "").takeIf { it.isNotBlank() },
                    isDone        = o.optBoolean("isDone", false),
                    createdAt     = o.optLong("createdAt", System.currentTimeMillis()),
                    repeatGroupId = o.optLong("repeatGroupId", 0).takeIf { it != 0L },
                    updatedAt     = remoteUpdatedAt,
                    completedAt   = o.optLong("completedAt", 0).takeIf { it != 0L },
                    startDate     = o.optString("startDate", "").takeIf { it.isNotBlank() },
                    isLocked      = o.optBoolean("isLocked", false),
                    googleEventId = o.optString("googleEventId", "").takeIf { it.isNotBlank() },
                    showInCalendar = o.optBoolean("showInCalendar", false)
                )
                val local = taskRepo.getById(remoteId)
                when {
                    local == null                     -> taskRepo.insert(remote)
                    remoteUpdatedAt > local.updatedAt -> taskRepo.updateRaw(remote)
                }
            }
        }

        // ── 체크리스트 upsert + items 동기화 필요 여부 미리 기록
        val clItemSyncNeeded = mutableSetOf<Long>()
        val remoteClIds = mutableSetOf<Long>()   // 받은 파일에 있는 체크리스트
        root.optJSONArray("checklists")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val remoteId        = o.getLong("id")
                val remoteUpdatedAt = o.optLong("updatedAt", 0L)
                if (remoteId in myDeletedIds) continue
                remoteClIds.add(remoteId)

                val remote = ChecklistModel(
                    id            = remoteId,
                    title         = o.getString("title"),
                    note          = o.optString("note", ""),
                    dueDate       = o.optString("dueDate", "").takeIf { it.isNotBlank() },
                    category      = o.optString("category", "").takeIf { it.isNotBlank() },
                    repeat        = runCatching {
                                        RepeatType.valueOf(o.optString("repeat", "NONE"))
                                    }.getOrDefault(RepeatType.NONE),
                    isDone        = o.optBoolean("isDone", false),
                    createdAt     = o.optLong("createdAt", System.currentTimeMillis()),
                    repeatGroupId = o.optLong("repeatGroupId", 0).takeIf { it != 0L },
                    updatedAt     = remoteUpdatedAt,
                    completedAt   = o.optLong("completedAt", 0).takeIf { it != 0L },
                    startDate     = o.optString("startDate", "").takeIf { it.isNotBlank() },
                    isLocked      = o.optBoolean("isLocked", false),
                    repeatNextWeek = o.optBoolean("repeatNextWeek", false),
                    dueTime       = o.optString("dueTime", "").takeIf { it.isNotBlank() },
                    showInCalendar = o.optBoolean("showInCalendar", false)
                )
                val local = checklistRepo.getById(remoteId)
                when {
                    local == null -> {
                        checklistRepo.insert(remote)
                        clItemSyncNeeded.add(remoteId)
                    }
                    remoteUpdatedAt > local.updatedAt -> {
                        checklistRepo.updateRaw(remote)
                        clItemSyncNeeded.add(remoteId)
                    }
                }
            }
        }

        // ── 체크리스트 하위 항목
        root.optJSONArray("items")?.let { arr ->
            val incomingByClId = mutableMapOf<Long, MutableList<ChecklistItemModel>>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val clId = o.getLong("checklistId")
                incomingByClId.getOrPut(clId) { mutableListOf() }.add(
                    ChecklistItemModel(
                        checklistId = clId,
                        title       = o.getString("title"),
                        isDone      = o.optBoolean("isDone", false),
                        order       = o.optInt("order", i),
                        memo        = o.optString("memo", "").takeIf { it.isNotBlank() }
                    )
                )
            }
            incomingByClId.forEach { (clId, incomingItems) ->
                if (clId !in clItemSyncNeeded) {
                    // 헤더 시각이 같아 건너뛰던 경우: 이 기기에 하위 항목이 하나도 없으면 받은 항목으로 채움
                    // (한쪽에만 항목이 남아 두 기기 표시·통계가 어긋나던 문제)
                    if (checklistRepo.getItems(clId).isEmpty()) {
                        incomingItems.forEach { inc -> checklistRepo.insertItem(inc.copy(id = 0)) }
                    }
                    return@forEach
                }

                // 전체 교체: 기존 항목 모두 삭제 후 remote 항목 전체 삽입
                checklistRepo.deleteAllItems(clId)
                incomingItems.forEach { inc ->
                    checklistRepo.insertItem(inc.copy(id = 0))  // id=0 → AUTOINCREMENT
                }
            }
            // 받은 파일엔 항목이 없는데 이 기기엔 있는 체크리스트 → 이 기기 내용을 다시 올려 맞춤
            if (remoteClIds.any { it !in incomingByClId.keys && checklistRepo.getItems(it).isNotEmpty() })
                needItemPush = true
        }

        // ── D-Days upsert
        root.optJSONArray("ddays")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val remoteId        = o.getLong("id")
                val remoteUpdatedAt = o.optLong("updatedAt", 0L)
                if (remoteId in myDeletedIds) continue

                val remote = DDayModel(
                    id          = remoteId,
                    title       = o.getString("title"),
                    note        = o.optString("note", ""),
                    dday        = o.getString("dday"),
                    category    = o.optString("category", "").takeIf { it.isNotBlank() },
                    isDone      = o.optBoolean("isDone", false),
                    createdAt   = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt   = remoteUpdatedAt,
                    completedAt = o.optLong("completedAt", 0).takeIf { it != 0L },
                    isLocked    = o.optBoolean("isLocked", false),
                    isEvent     = o.optBoolean("isEvent", false),
                    startDate   = o.optString("startDate", "").takeIf { it.isNotBlank() },
                    startTime   = o.optString("startTime", "").takeIf { it.isNotBlank() },
                    endTime     = o.optString("endTime", "").takeIf { it.isNotBlank() },
                    googleEventId = o.optString("googleEventId", "").takeIf { it.isNotBlank() },
                    timeZone    = o.optString("timeZone", "").takeIf { it.isNotBlank() }
                )
                val local = ddayRepo.getById(remoteId)
                when {
                    local == null                     -> ddayRepo.insert(remote)
                    remoteUpdatedAt > local.updatedAt -> ddayRepo.updateRaw(remote)
                    // 상대 기기가 캘린더에 올린 뒤 연결 id 만 붙인 경우 (수정 시각은 그대로라 위에서 안 걸림)
                    local.googleEventId == null && remote.googleEventId != null ->
                        ddayRepo.updateRaw(local.copy(googleEventId = remote.googleEventId))
                }
            }
        }

        // ── 메모 upsert
        root.optJSONArray("memos")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val remoteId  = o.getLong("id")
                if (remoteId in myDeletedIds) continue
                val remoteUpd = o.optLong("updatedAt", 0L)
                val remote = MemoModel(
                    id        = remoteId,
                    body      = o.optString("body", ""),
                    category  = o.optString("category", "").takeIf { it.isNotBlank() },
                    createdAt = o.optLong("createdAt", remoteId),
                    updatedAt = remoteUpd,
                    isLocked  = o.optBoolean("isLocked", false)
                )
                val local = memoRepo?.getById(remoteId)
                when {
                    local == null               -> memoRepo?.updateRaw(remote)
                    remoteUpd > local.updatedAt -> memoRepo?.updateRaw(remote)
                }
            }
        }

        // ── 첨부파일 메타데이터 수신 (lazy download - 탭할 때 실제 파일 다운로드)
        val repo = attachmentRepo ?: return
        root.optJSONArray("attachments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id          = o.optString("id", "").takeIf { it.isNotBlank() } ?: continue
                val dropboxPath = o.optString("dropboxPath", "").takeIf { it.isNotBlank() } ?: continue

                // 이미 있으면 스킵
                if (db().attachmentQueries.selectById(id).executeAsOneOrNull() != null) continue

                val ownerType = o.getString("ownerType")
                val ownerId   = o.getLong("ownerId")
                val fileName  = o.getString("fileName")
                val mimeType  = o.optString("mimeType", "")
                val fileSize  = o.optLong("fileSize", 0L)
                val createdAt = o.optLong("createdAt", System.currentTimeMillis())

                // ID별 하위 디렉토리에 원본 파일명 그대로 (lazy 다운로드 시 동일 경로 사용)
                val ownerDir  = java.io.File(repo.attachDir, "${ownerType}_${ownerId}_${id}")
                val localFile = java.io.File(ownerDir, fileName)

                db().attachmentQueries.insert(
                    id, ownerType, ownerId, fileName, localFile.absolutePath,
                    dropboxPath, mimeType, fileSize, "done", createdAt
                )
                // 파일은 탭할 때 lazy 다운로드
            }
        }

        // ── Top 키 동기화 (updatedAt 비교 - 더 최신인 쪽으로 업데이트)
        val remoteTopKey       = root.optString("topKey", "")
        val remoteTopUpdatedAt = root.optLong("topUpdatedAt", 0L)
        val localTopUpdatedAt  = repeatSettings?.getTopUpdatedAt() ?: 0L
        if (remoteTopUpdatedAt > localTopUpdatedAt) {
            repeatSettings?.setTopKeyFromRemote(remoteTopKey, remoteTopUpdatedAt)
        }

        dedupRepeatOccurrences()
    }

    /**
     * 자가 수리: 두 기기가 같은 반복 회차를 각자 생성해 병합으로 중복이 생긴 경우,
     * 같은 (repeatGroupId, dueDate)의 미완료 회차를 하나만 남기고 정리한다.
     * (id가 가장 작은 = 먼저 생성된 것 유지, 나머지는 삭제 + 톰스톤으로 전파)
     * repeatGroupId가 없는 항목은 반복 유래를 특정할 수 없어 건드리지 않는다.
     */
    private suspend fun dedupRepeatOccurrences() {
        runCatching {
            checklistRepo.getAll()
                .filter { !it.isDone && it.repeatGroupId != null }
                .groupBy { it.repeatGroupId!! to (it.dueDate ?: "") }
                .values.filter { it.size > 1 }
                .forEach { dups ->
                    dups.sortedBy { it.id }.drop(1).forEach { extra ->
                        checklistRepo.delete(extra)   // 삭제로그 포함 → 동기화로 전파
                    }
                }
            // 주간운동 차주반복이 두 기기에서 동시에 생성돼 같은 주에 겹친 경우: 아직 아무것도 기록하지 않은 빈 쪽만 정리
            checklistRepo.getAll()
                .filter { com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(it.title) && !it.isDone }
                .groupBy { c ->
                    (c.startDate ?: c.dueDate)
                        ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                        ?.let { d -> d.minusDays((d.dayOfWeek.value - 1).toLong()) }
                }
                .filterKeys { it != null }
                .values.filter { it.size > 1 }
                .forEach { dups ->
                    val empties = dups.filter { c ->
                        checklistRepo.getItems(c.id).all { !it.isDone && it.memo.isNullOrBlank() }
                    }
                    // 기록이 있는 쪽이 있으면 빈 쪽을 모두 정리, 전부 비었으면 id가 가장 작은 것 하나만 남김
                    val toDelete = if (empties.size < dups.size) empties else empties.sortedBy { it.id }.drop(1)
                    toDelete.forEach { extra ->
                        checklistRepo.delete(extra)   // 삭제로그 포함 → 동기화로 전파
                    }
                }
            taskRepo.getAll()
                .filter { !it.isDone && it.repeatGroupId != null }
                .groupBy { it.repeatGroupId!! to (it.dueDate ?: "") }
                .values.filter { it.size > 1 }
                .forEach { dups ->
                    dups.sortedBy { it.id }.drop(1).forEach { extra ->
                        taskRepo.delete(extra)
                    }
                }
        }
    }
}
