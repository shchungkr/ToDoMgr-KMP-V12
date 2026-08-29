package com.done.app.util

import com.done.app.model.ChecklistItemModel
import com.done.app.model.ChecklistModel
import com.done.app.model.DDayModel
import com.done.app.model.TaskModel
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object DesktopExcelExporter {

    data class ExportData(
        val tasks: List<TaskModel>,
        val checklists: List<ChecklistModel>,
        val checklistItems: Map<Long, List<ChecklistItemModel>>,
        val ddays: List<DDayModel>
    )

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val tsFmt   = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

    fun export(data: ExportData, out: OutputStream) {
        val rows = buildRows(data)
        ZipOutputStream(out.buffered()).use { zip ->
            writeEntry(zip, "[Content_Types].xml", contentTypes())
            writeEntry(zip, "_rels/.rels", rels())
            writeEntry(zip, "xl/workbook.xml", workbook())
            writeEntry(zip, "xl/_rels/workbook.xml.rels", workbookRels())
            writeEntry(zip, "xl/styles.xml", styles())
            writeEntry(zip, "xl/worksheets/sheet1.xml", sheet(rows))
        }
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private val HEADERS = listOf(
        "유형", "제목", "메모", "마감일", "마감시간", "시작날짜",
        "카테고리", "반복", "하위항목", "완료여부", "완료일", "생성일"
    )

    private fun buildRows(data: ExportData): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        rows.add(HEADERS)

        data.ddays.forEach { d ->
            rows.add(listOf(
                "D-Day", d.title, d.note ?: "", d.dday ?: "", "", "",
                d.category ?: "", "", "",
                if (d.isDone) "완료" else "미완료",
                d.completedAt?.let { tsFmt.format(Date(it)) } ?: "",
                d.createdAt?.let { dateFmt.format(Date(it)) } ?: ""
            ))
        }

        data.checklists.forEach { cl ->
            val items = data.checklistItems[cl.id] ?: emptyList()
            val subStr = if (items.isEmpty()) "" else
                items.joinToString(" / ") { "${if (it.isDone) "✅" else "❌"} ${it.title}" }
            rows.add(listOf(
                "체크리스트", cl.title, cl.note ?: "",
                cl.dueDate ?: "", "", cl.startDate ?: "",
                cl.category ?: "", cl.repeat.name,
                subStr,
                if (cl.isDone) "완료" else "미완료",
                cl.completedAt?.let { tsFmt.format(Date(it)) } ?: "",
                cl.createdAt?.let { dateFmt.format(Date(it)) } ?: ""
            ))
        }

        data.tasks.forEach { t ->
            rows.add(listOf(
                "할일", t.title, t.note ?: "",
                t.dueDate ?: "", t.dueTime ?: "", t.startDate ?: "",
                t.category ?: "", t.repeat.name, "",
                if (t.isDone) "완료" else "미완료",
                t.completedAt?.let { tsFmt.format(Date(it)) } ?: "",
                t.createdAt?.let { dateFmt.format(Date(it)) } ?: ""
            ))
        }
        return rows
    }

    private fun cell(col: Int, row: Int, value: String): String {
        val colLetter = ('A' + col).toString()
        val safe = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")
            .replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), "")
        return """<c r="$colLetter${row + 1}" t="inlineStr"><is><t>$safe</t></is></c>"""
    }

    private fun sheet(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/sheet">""")
        sb.append("<cols>")
        listOf(10, 25, 30, 12, 10, 12, 12, 8, 40, 8, 18, 12).forEachIndexed { i, w ->
            sb.append("""<col min="${i+1}" max="${i+1}" width="$w" customWidth="1"/>""")
        }
        sb.append("</cols><sheetData>")
        rows.forEachIndexed { rowIdx, cols ->
            sb.append("""<row r="${rowIdx + 1}">""")
            cols.forEachIndexed { colIdx, value -> sb.append(cell(colIdx, rowIdx, value)) }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun contentTypes() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

    private fun rels() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private fun workbook() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/sheet" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="할일목록" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

    private fun workbookRels() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private fun styles() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/sheet">
  <fonts><font><sz val="11"/><name val="Calibri"/></font></fonts>
  <fills><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
  <borders><border><left/><right/><top/><bottom/><diagonal/></border></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/></cellXfs>
</styleSheet>"""
}
