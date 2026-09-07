package com.done.app.util

import com.done.app.model.ChecklistItemModel
import com.done.app.model.ChecklistModel
import com.done.app.model.DDayModel
import com.done.app.model.MemoModel
import com.done.app.model.TaskModel
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CSV 내보내기 (UTF-8 BOM 포함 — Excel에서 한글 깨짐 없이 열림)
 * 하위항목은 A방식: 한 셀에 합치기 (✅ 완료 / ❌ 미완료)
 */
object DesktopCsvExporter {

    data class ExportData(
        val tasks: List<TaskModel>,
        val checklists: List<ChecklistModel>,
        val checklistItems: Map<Long, List<ChecklistItemModel>>,
        val ddays: List<DDayModel>,
        val memos: List<MemoModel> = emptyList()
    )

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val tsFmt   = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    private val HEADERS = listOf(
        "유형", "제목", "메모", "마감일", "마감시간", "시작날짜",
        "카테고리", "반복", "하위항목", "완료여부", "완료일", "생성일"
    )

    fun export(data: ExportData, out: OutputStream) {
        OutputStreamWriter(out, Charsets.UTF_8).buffered().use { w ->
            w.write("\uFEFF") // UTF-8 BOM for Excel
            w.write(toCsvRow(HEADERS))
            data.ddays.forEach { d ->
                w.write(toCsvRow(listOf(
                    "D-Day", d.title, d.note ?: "", d.dday ?: "", "", "",
                    d.category ?: "", "", "",
                    if (d.isDone) "완료" else "미완료",
                    d.completedAt?.let { tsFmt.format(Date(it)) } ?: "",
                    d.createdAt?.let { dateFmt.format(Date(it)) } ?: ""
                )))
            }
            data.checklists.forEach { cl ->
                val items = data.checklistItems[cl.id] ?: emptyList()
                val subStr = if (items.isEmpty()) "" else
                    items.joinToString(" / ") { "${if (it.isDone) "✅" else "❌"} ${it.title}" }
                w.write(toCsvRow(listOf(
                    "체크리스트", cl.title, cl.note ?: "",
                    cl.dueDate ?: "", "", cl.startDate ?: "",
                    cl.category ?: "", cl.repeat.name, subStr,
                    if (cl.isDone) "완료" else "미완료",
                    cl.completedAt?.let { tsFmt.format(Date(it)) } ?: "",
                    cl.createdAt?.let { dateFmt.format(Date(it)) } ?: ""
                )))
            }
            data.tasks.forEach { t ->
                w.write(toCsvRow(listOf(
                    "할일", t.title, t.note ?: "",
                    t.dueDate ?: "", t.dueTime ?: "", t.startDate ?: "",
                    t.category ?: "", t.repeat.name, "",
                    if (t.isDone) "완료" else "미완료",
                    t.completedAt?.let { tsFmt.format(Date(it)) } ?: "",
                    t.createdAt?.let { dateFmt.format(Date(it)) } ?: ""
                )))
            }
            data.memos.forEach { m ->
                w.write(toCsvRow(listOf(
                    "메모", "", m.body,
                    "", "", "",
                    m.category ?: "", "", "",
                    "",
                    tsFmt.format(Date(m.updatedAt)),
                    dateFmt.format(Date(m.createdAt))
                )))
            }
        }
    }

    private fun escape(v: String): String =
        if (v.contains(',') || v.contains('"') || v.contains('\n'))
            "\"${v.replace("\"", "\"\"")}\""
        else v

    private fun toCsvRow(cols: List<String>) =
        cols.joinToString(",") { escape(it) } + "\r\n"
}
