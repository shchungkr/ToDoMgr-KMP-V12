package com.done.app.data

import com.done.app.model.*
import com.done.app.repository.ChecklistRepository
import com.done.app.repository.DDayRepository
import com.done.app.repository.MemoRepository
import com.done.app.repository.TaskRepository
import com.done.app.trash.TrashSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 휴지통 한 건 (type: task | checklist | dday | memo) */
data class TrashEntry(
    val tid: Long, val type: String, val title: String, val deletedAt: Long,
    val data: JSONObject, val items: JSONArray
)

/**
 * 삭제한 항목을 30일간 보관하는 로컬 휴지통 (이 기기에만 저장, 동기화 안 함).
 * 파일: trash.json. 복구하면 새 ID 로 다시 만들어 동기화 삭제 기록과 충돌하지 않는다.
 */
class TrashStore(
    private val file: File,
    private val taskRepo: TaskRepository,
    private val checklistRepo: ChecklistRepository,
    private val ddayRepo: DDayRepository,
    private val memoRepo: MemoRepository?
) : TrashSink {

    companion object { const val KEEP_DAYS = 30L }

    private val _entries = MutableStateFlow<List<TrashEntry>>(emptyList())
    val entries: StateFlow<List<TrashEntry>> = _entries
    private val lock = Any()
    private var seq = 0L
    private var idSeq = 0L

    private val removed = mutableMapOf<Long, Long>()   // 복구/완전삭제한 tid -> 처리 시각 (다른 기기에도 전파)

    init { load(); purgeExpired() }

    private fun nextTid(): Long = synchronized(lock) { seq += 1; System.currentTimeMillis() * 1000 + (seq % 1000) }

    // ── 저장/불러오기 ─────────────────────────────────────

    private fun parseEntries(arr: JSONArray?, into: MutableList<TrashEntry>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            runCatching {
                val o = arr.getJSONObject(i)
                into += TrashEntry(o.getLong("tid"), o.getString("type"), o.optString("title", ""),
                    o.getLong("deletedAt"), o.getJSONObject("data"), o.optJSONArray("items") ?: JSONArray())
            }
        }
    }

    private fun load() = synchronized(lock) {
        val list = mutableListOf<TrashEntry>()
        runCatching {
            if (file.exists()) {
                val text = file.readText()
                val root = if (text.trimStart().startsWith("[")) JSONObject().put("entries", JSONArray(text)) else JSONObject(text)
                parseEntries(root.optJSONArray("entries"), list)
                root.optJSONArray("removed")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i); removed[o.getLong("tid")] = o.optLong("at", 0L)
                    }
                }
            }
        }
        _entries.value = list
    }

    private fun entriesJson(list: List<TrashEntry>): JSONArray {
        val arr = JSONArray()
        list.forEach { e -> arr.put(JSONObject().apply {
            put("tid", e.tid); put("type", e.type); put("title", e.title)
            put("deletedAt", e.deletedAt); put("data", e.data); put("items", e.items)
        }) }
        return arr
    }

    private fun removedJson(): JSONArray {
        val arr = JSONArray()
        removed.forEach { (tid, at) -> arr.put(JSONObject().apply { put("tid", tid); put("at", at) }) }
        return arr
    }

    private fun persist(list: List<TrashEntry>) {
        runCatching {
            file.writeText(JSONObject().apply {
                put("entries", entriesJson(list)); put("removed", removedJson())
            }.toString())
        }
    }

    // ── 동기화 (Dropbox JSON 의 "trash" / "trash_removed") ─────
    fun exportEntries(): JSONArray = synchronized(lock) { entriesJson(_entries.value) }
    fun exportRemoved(): JSONArray = synchronized(lock) { removedJson() }

    /** 다른 기기의 휴지통을 합친다: 합집합에서 처리된(복구/완전삭제) 항목과 30일 지난 항목은 제외. 바뀌었으면 true */
    fun mergeRemote(remoteEntries: JSONArray?, remoteRemoved: JSONArray?): Boolean = synchronized(lock) {
        var changed = false
        if (remoteRemoved != null) {
            for (i in 0 until remoteRemoved.length()) {
                runCatching {
                    val o = remoteRemoved.getJSONObject(i)
                    if (removed.put(o.getLong("tid"), o.optLong("at", 0L)) == null) changed = true
                }
            }
        }
        val limit = System.currentTimeMillis() - KEEP_DAYS * 24L * 60L * 60L * 1000L
        val byTid = _entries.value.associateBy { it.tid }.toMutableMap()
        val incoming = mutableListOf<TrashEntry>()
        parseEntries(remoteEntries, incoming)
        incoming.forEach {
            if (it.tid !in removed && it.tid !in byTid && it.deletedAt >= limit) { byTid[it.tid] = it; changed = true }
        }
        val merged = byTid.values.filter { it.tid !in removed }.sortedBy { it.deletedAt }
        if (merged.size != _entries.value.size) changed = true
        if (changed) { _entries.value = merged; persist(merged) }
        changed
    }

    private fun add(entries: List<TrashEntry>) = synchronized(lock) {
        val list = _entries.value + entries
        _entries.value = list
        persist(list)
    }

    /** 30일 지난 항목과 오래된 처리 기록 정리 */
    fun purgeExpired() = synchronized(lock) {
        val now = System.currentTimeMillis()
        val limit = now - KEEP_DAYS * 24L * 60L * 60L * 1000L
        val kept = _entries.value.filter { it.deletedAt >= limit }
        var changed = kept.size != _entries.value.size
        val tombLimit = now - (KEEP_DAYS + 1) * 24L * 60L * 60L * 1000L
        if (removed.entries.removeAll { it.value in 1 until tombLimit }) changed = true
        if (changed) { _entries.value = kept; persist(kept) }
    }

    fun deletePermanently(tid: Long) = synchronized(lock) {
        removed[tid] = System.currentTimeMillis()
        val list = _entries.value.filter { it.tid != tid }
        _entries.value = list; persist(list)
    }

    fun emptyAll() = synchronized(lock) {
        val now = System.currentTimeMillis()
        _entries.value.forEach { removed[it.tid] = now }
        _entries.value = emptyList(); persist(emptyList())
    }

    // ── 기록 (TrashSink) ──────────────────────────────────
    override fun tasks(list: List<TaskModel>) {
        val now = System.currentTimeMillis()
        add(list.map { t -> TrashEntry(nextTid(), "task", t.title, now, JSONObject().apply {
            put("srcId", t.id); put("title", t.title); put("note", t.note); put("dueDate", t.dueDate ?: JSONObject.NULL)
            put("dueTime", t.dueTime ?: JSONObject.NULL); put("category", t.category ?: JSONObject.NULL)
            put("repeat", t.repeat.name); put("repeatDays", t.repeatDays)
            put("repeatEndDate", t.repeatEndDate ?: JSONObject.NULL)
            put("isDone", t.isDone); put("createdAt", t.createdAt)
            put("repeatGroupId", t.repeatGroupId ?: JSONObject.NULL)
            put("completedAt", t.completedAt ?: JSONObject.NULL)
            put("startDate", t.startDate ?: JSONObject.NULL); put("isLocked", t.isLocked)
        }, JSONArray()) })
    }

    override fun checklists(list: List<Pair<ChecklistModel, List<ChecklistItemModel>>>) {
        val now = System.currentTimeMillis()
        add(list.map { (c, its) -> TrashEntry(nextTid(), "checklist", c.title, now, JSONObject().apply {
            put("srcId", c.id); put("title", c.title); put("note", c.note); put("dueDate", c.dueDate ?: JSONObject.NULL)
            put("category", c.category ?: JSONObject.NULL); put("repeat", c.repeat.name)
            put("isDone", c.isDone); put("createdAt", c.createdAt)
            put("repeatGroupId", c.repeatGroupId ?: JSONObject.NULL)
            put("completedAt", c.completedAt ?: JSONObject.NULL)
            put("startDate", c.startDate ?: JSONObject.NULL); put("isLocked", c.isLocked)
            put("repeatNextWeek", c.repeatNextWeek)
            put("dueTime", c.dueTime ?: JSONObject.NULL)
        }, JSONArray(its.map { i -> JSONObject().apply {
            put("title", i.title); put("isDone", i.isDone); put("order", i.order)
            put("memo", i.memo ?: JSONObject.NULL)
        } })) })
    }

    override fun ddays(list: List<DDayModel>) {
        val now = System.currentTimeMillis()
        add(list.map { d -> TrashEntry(nextTid(), "dday", d.title, now, JSONObject().apply {
            put("srcId", d.id); put("title", d.title); put("note", d.note); put("dday", d.dday)
            put("category", d.category ?: JSONObject.NULL); put("isDone", d.isDone)
            put("createdAt", d.createdAt); put("completedAt", d.completedAt ?: JSONObject.NULL)
            put("isLocked", d.isLocked)
            put("isEvent", d.isEvent); put("startDate", d.startDate ?: JSONObject.NULL)
            put("startTime", d.startTime ?: JSONObject.NULL); put("endTime", d.endTime ?: JSONObject.NULL)
            put("timeZone", d.timeZone ?: JSONObject.NULL)
        }, JSONArray()) })
    }

    override fun memos(list: List<MemoModel>) {
        val now = System.currentTimeMillis()
        add(list.map { m -> TrashEntry(nextTid(), "memo", m.body.lineSequence().firstOrNull().orEmpty().take(30), now,
            JSONObject().apply {
                put("body", m.body); put("category", m.category ?: JSONObject.NULL)
                put("createdAt", m.createdAt); put("isLocked", m.isLocked)
            }, JSONArray()) })
    }

    // ── 복구 ──────────────────────────────────────────────
    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }
    private fun JSONObject.lng(k: String): Long? = if (isNull(k) || !has(k)) null else getLong(k)

    private fun newId(): Long = synchronized(lock) { idSeq += 1; System.currentTimeMillis() + idSeq }

    /** 일괄 삭제 되돌리기: (종류, 원래 ID) 로 휴지통 항목을 찾아 복구. 복구한 개수 */
    suspend fun restoreBySrc(keys: List<Pair<String, Long>>): Int {
        val want = keys.toSet()
        val hits = _entries.value.filter { (it.type to it.data.optLong("srcId", -1L)) in want }
        return hits.count { restore(it) }
    }

    /** 원래 내용 그대로(카테고리·날짜·반복·완료상태 유지) 새 ID 로 복구. 성공하면 휴지통에서 제거. */
    suspend fun restore(e: TrashEntry): Boolean {
        val d = e.data
        val now = System.currentTimeMillis()
        runCatching {
            when (e.type) {
                "task" -> taskRepo.insert(TaskModel(
                    id = newId(), title = d.getString("title"), note = d.optString("note", ""),
                    dueDate = d.str("dueDate"), dueTime = d.str("dueTime"), category = d.str("category"),
                    repeat = runCatching { RepeatType.valueOf(d.optString("repeat", "NONE")) }.getOrDefault(RepeatType.NONE),
                    repeatDays = d.optString("repeatDays", ""), repeatEndDate = d.str("repeatEndDate"),
                    isDone = d.optBoolean("isDone"), createdAt = d.optLong("createdAt", now),
                    repeatGroupId = d.lng("repeatGroupId"), updatedAt = now,
                    completedAt = d.lng("completedAt"), startDate = d.str("startDate"),
                    isLocked = d.optBoolean("isLocked"), googleEventId = null))
                "checklist" -> {
                    val id = newId()
                    checklistRepo.insert(ChecklistModel(
                        id = id, title = d.getString("title"), note = d.optString("note", ""),
                        dueDate = d.str("dueDate"), category = d.str("category"),
                        repeat = runCatching { RepeatType.valueOf(d.optString("repeat", "NONE")) }.getOrDefault(RepeatType.NONE),
                        isDone = d.optBoolean("isDone"), createdAt = d.optLong("createdAt", now),
                        repeatGroupId = d.lng("repeatGroupId"), updatedAt = now,
                        completedAt = d.lng("completedAt"), startDate = d.str("startDate"),
                        isLocked = d.optBoolean("isLocked"), repeatNextWeek = d.optBoolean("repeatNextWeek"),
                        dueTime = d.str("dueTime")))
                    for (i in 0 until e.items.length()) {
                        val o = e.items.getJSONObject(i)
                        checklistRepo.insertItem(ChecklistItemModel(
                            checklistId = id, title = o.getString("title"),
                            isDone = o.optBoolean("isDone"), order = o.optInt("order", i), memo = o.str("memo")))
                    }
                }
                "dday" -> ddayRepo.insert(DDayModel(
                    id = newId(), title = d.getString("title"), note = d.optString("note", ""),
                    dday = d.getString("dday"), category = d.str("category"), isDone = d.optBoolean("isDone"),
                    createdAt = d.optLong("createdAt", now), updatedAt = now,
                    completedAt = d.lng("completedAt"), isLocked = d.optBoolean("isLocked"),
                    isEvent = d.optBoolean("isEvent"), startDate = d.str("startDate"),
                    startTime = d.str("startTime"), endTime = d.str("endTime"), googleEventId = null,
                    timeZone = d.str("timeZone")))
                "memo" -> memoRepo?.insert(MemoModel(
                    id = newId(), body = d.optString("body", ""), category = d.str("category"),
                    createdAt = d.optLong("createdAt", now), updatedAt = now, isLocked = d.optBoolean("isLocked")))
                else -> return false
            }
        }.onFailure { return false }
        deletePermanently(e.tid)
        return true
    }
}
