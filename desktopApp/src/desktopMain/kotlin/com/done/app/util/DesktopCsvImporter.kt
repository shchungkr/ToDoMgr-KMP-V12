package com.done.app.util

import com.done.app.model.ChecklistItemModel
import com.done.app.model.ChecklistModel
import com.done.app.model.DDayModel
import com.done.app.model.MemoModel
import com.done.app.model.TaskModel
import java.io.InputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale

object DesktopCsvImporter {

    data class ImportResult(
        val tasks: List<TaskModel>,
        val checklists: List<ChecklistModel>,
        val checklistSubs: Map<Long, List<Pair<String, Boolean>>>,
        val ddays: List<DDayModel>,
        val memos: List<MemoModel> = emptyList(),
        val skipped: Int
    )

    private val tsFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    /** 다양한 날짜 포맷을 yyyy-MM-dd 로 정규화 */
    private fun normalizeDate(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim().trimStart('\uFEFF')
        if (s.isBlank()) return null
        if (s.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return s
        val fmts = listOf(
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm", "yyyy/MM/dd",
            "MM/dd/yyyy", "M/d/yyyy", "dd/MM/yyyy", "d/M/yyyy", "yyyy.MM.dd"
        )
        val outFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (fmt in fmts) {
            runCatching {
                val d = SimpleDateFormat(fmt, Locale.US).apply { isLenient = false }.parse(s)
                if (d != null) return outFmt.format(d)
            }
        }
        return null
    }

    fun parse(input: InputStream): ImportResult {
        val tasks      = mutableListOf<TaskModel>()
        val checklists = mutableListOf<ChecklistModel>()
        val clSubs     = mutableMapOf<Long, List<Pair<String, Boolean>>>()
        val ddays      = mutableListOf<DDayModel>()
        var skipped    = 0
        val memos      = mutableListOf<MemoModel>()

        val lines = InputStreamReader(input, Charsets.UTF_8).buffered().readLines()
        val dataLines = lines.dropWhile { it.trimStart('\uFEFF').startsWith("유형") || it.isBlank() }

        val baseId = System.currentTimeMillis()
        var idCounter = 0L

        dataLines.forEachIndexed { _, line ->
            if (line.isBlank()) return@forEachIndexed
            val cols = parseCsvLine(line)
            val typeCheck = cols.getOrElse(0) { "" }.trim().trimStart('\uFEFF')
            if (typeCheck != "메모" && cols.size < 9) { skipped++; return@forEachIndexed }

            val type         = cols.getOrElse(0) { "" }.trim().trimStart('\uFEFF')
            val title        = cols.getOrElse(1) { "" }.trim()
            val note         = cols.getOrElse(2) { "" }.trim()
            val dueDate      = normalizeDate(cols.getOrElse(3) { "" })
            val dueTime      = cols.getOrElse(4) { "" }.trim().ifBlank { null }
            val startDate    = normalizeDate(cols.getOrElse(5) { "" })
            val category     = cols.getOrElse(6) { "" }.trim().ifBlank { null }
            val repeatStr    = cols.getOrElse(7) { "" }.trim()
            val subStr       = cols.getOrElse(8) { "" }.trim()
            val doneStr      = cols.getOrElse(9) { "" }.trim()
            val completedStr = cols.getOrElse(10) { "" }.trim()
            val createdStr   = cols.getOrElse(11) { "" }.trim()

            if (title.isBlank() && type != "메모") { skipped++; return@forEachIndexed }

            val isDone      = doneStr == "완료"
            val completedAt = runCatching { tsFmt.parse(completedStr)?.time }.getOrNull()
            val createdAt   = runCatching { tsFmt.parse(createdStr)?.time }.getOrNull()
                ?: normalizeDate(createdStr)?.let {
                    runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(it)?.time }.getOrNull()
                }
                ?: System.currentTimeMillis()
            val repeat = runCatching {
                com.done.app.model.RepeatType.valueOf(repeatStr.ifBlank { "NONE" })
            }.getOrDefault(com.done.app.model.RepeatType.NONE)
            val newId = baseId + (++idCounter)

            when (type) {
                "할일" -> tasks.add(TaskModel(
                    id = newId, title = title, note = note,
                    dueDate = dueDate, dueTime = dueTime, startDate = startDate,
                    category = category, repeat = repeat,
                    isDone = isDone, completedAt = completedAt, createdAt = createdAt
                ))
                "체크리스트" -> {
                    checklists.add(ChecklistModel(
                        id = newId, title = title, note = note,
                        dueDate = dueDate, startDate = startDate,
                        category = category, repeat = repeat,
                        isDone = isDone, completedAt = completedAt, createdAt = createdAt
                    ))
                    if (subStr.isNotBlank()) {
                        val subItems = subStr.split(" / ").mapNotNull { item ->
                            val trimmed = item.trim()
                            when {
                                trimmed.startsWith("✅ ") -> Pair(trimmed.removePrefix("✅ ").trim(), true)
                                trimmed.startsWith("❌ ") -> Pair(trimmed.removePrefix("❌ ").trim(), false)
                                trimmed.isNotBlank()      -> Pair(trimmed, false)
                                else -> null
                            }
                        }
                        if (subItems.isNotEmpty()) clSubs[newId] = subItems
                    }
                }
                "D-Day" -> {
                    val ddayDate = dueDate ?: run { skipped++; return@forEachIndexed }
                    ddays.add(DDayModel(
                        id = newId, title = title, note = note,
                        dday = ddayDate, category = category,
                        isDone = isDone, completedAt = completedAt, createdAt = createdAt
                    ))
                }
                "메모" -> {
                    val mBody = note
                    val updatedAt = completedAt ?: createdAt
                    memos.add(MemoModel(
                        id = newId, body = mBody,
                        category = category,
                        createdAt = createdAt,
                        updatedAt = updatedAt
                    ))
                }
                else -> skipped++
            }
        }
        return ImportResult(tasks, checklists, clSubs, ddays, memos, skipped)
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuote = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuote && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"'); i += 2
                }
                c == '"' -> { inQuote = !inQuote; i++ }
                c == ',' && !inQuote -> { result.add(sb.toString()); sb.clear(); i++ }
                else -> { sb.append(c); i++ }
            }
        }
        result.add(sb.toString())
        return result
    }
}
