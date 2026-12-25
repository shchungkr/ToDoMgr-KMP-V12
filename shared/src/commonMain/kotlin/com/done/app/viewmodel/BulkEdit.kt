package com.done.app.viewmodel

import com.done.app.model.ChecklistModel
import com.done.app.model.DDayModel
import com.done.app.model.TaskModel
import com.done.app.util.DateUtil
import com.done.app.util.EventZones
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 일괄 변경 (데스크탑 1단계)
 *  - 대상: 할일 · 체크리스트 · 일정 · D-Day 를 [Target] 하나로 감쌈
 *  - 작업: [Op] 는 "의미" 단위. 유형마다 어떤 필드를 바꿀지는 [plan] 안에서만 결정
 *  - 적용 불가 항목은 빼지 않고 reason 으로 "해당 없음" 사유를 돌려줌 (미리보기에서 회색 표시)
 *  - 되돌리기는 바꾸기 전 객체 전체를 저장해 두었다가 그대로 다시 저장
 */
object BulkEdit {
    enum class Kind(val icon: String, val label: String) {
        TASK("○", "할일"), CL("☰", "체크리스트"), EVENT("▣", "일정"), DDAY("◆", "D-Day")
    }

    data class Target(val key: String, val kind: Kind, val title: String, val category: String?,
                      val isDone: Boolean, val locked: Boolean, val date: String?, val orig: Any)

    sealed class Op {
        data class Category(val cat: String?) : Op()
        data class ShiftDate(val days: Int) : Op()
        /** time = null 이면 시간 삭제 */
        data class SetTime(val time: String?) : Op()
        data class SetDone(val done: Boolean) : Op()
        /** 특정 날짜로: 할일·체크리스트는 마감일(시작일은 같은 간격만큼), 일정은 시작일(종료일 같이), D-Day 는 날짜 */
        data class SetDate(val date: String) : Op()
        /** 제목에서 정규식 find 를 replace 로 바꿈 ($1 같은 그룹 사용 가능) */
        data class ReplaceTitle(val find: Regex, val replace: String) : Op()
        /** 메모 앞/뒤에 덧붙이기 (이미 들어 있으면 건너뜀) */
        data class AppendNote(val text: String, val front: Boolean) : Op()
        /** 휴지통으로 이동 (반복은 이 회차만) */
        object Delete : Op()
    }

    /** 삭제 계획의 after 값 */
    data class Del(val orig: Any)

    /** after == null 이면 바뀌지 않음 (reason 에 사유) */
    data class Plan(val target: Target, val after: Any?, val desc: String, val reason: String?)

    fun targetOf(t: TaskModel) = Target("T:${t.id}", Kind.TASK, t.title, t.category, t.isDone, t.isLocked, t.dueDate, t)
    fun targetOf(c: ChecklistModel) = Target("C:${c.id}", Kind.CL, c.title, c.category, c.isDone, c.isLocked, c.dueDate, c)
    fun targetOf(d: DDayModel) = Target("dday:${d.id}", if (d.isEvent) Kind.EVENT else Kind.DDAY,
        d.title, d.category, d.isDone, d.isLocked, if (d.isEvent) (d.startDate ?: d.dday) else d.dday, d)

    /** 제목 정규식 검색. 잘못된 정규식이면 null */
    fun compile(pattern: String): Regex? =
        if (pattern.isBlank()) null else runCatching { Regex(pattern) }.getOrNull()

    // ── 표시용
    fun d(s: String?): String = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.let { "${it.monthValue}.${it.dayOfMonth}(${DateUtil.koDow(it)})" } ?: "없음"
    fun t(s: String?): String = s?.takeIf { it.isNotBlank() }?.let {
        val h = it.substringBefore(":").toIntOrNull() ?: return it
        val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
        "${if (h < 12) "오전" else "오후"} $h12:${it.substringAfter(":", "00")}"
    } ?: "없음"
    private fun sh(s: String?, n: Int): String? = s?.takeIf { it.isNotBlank() }
        ?.let { runCatching { LocalDate.parse(it).plusDays(n.toLong()).toString() }.getOrNull() ?: it }

    fun plan(tg: Target, op: Op): Plan {
        if (tg.locked) return Plan(tg, null, "", "잠김")
        val now = System.currentTimeMillis()
        return when (op) {
            is Op.Category -> {
                val cat = op.cat?.trim()?.takeIf { it.isNotEmpty() }?.take(6)
                if (tg.category == cat) return Plan(tg, null, "", "이미 같음")
                val after: Any = when (val o = tg.orig) {
                    is TaskModel -> o.copy(category = cat)
                    is ChecklistModel -> o.copy(category = cat)
                    is DDayModel -> o.copy(category = cat)
                    else -> return Plan(tg, null, "", "해당 없음")
                }
                Plan(tg, after, "카테고리 ${tg.category ?: "없음"} → ${cat ?: "없음"}", null)
            }
            is Op.ShiftDate -> {
                if (op.days == 0) return Plan(tg, null, "", "0일")
                when (val o = tg.orig) {
                    is TaskModel -> if (o.dueDate.isNullOrBlank()) Plan(tg, null, "", "날짜 없음")
                        else { val a = o.copy(dueDate = sh(o.dueDate, op.days), startDate = sh(o.startDate, op.days))
                            Plan(tg, a, "마감 ${d(o.dueDate)} → ${d(a.dueDate)}", null) }
                    is ChecklistModel -> if (o.dueDate.isNullOrBlank()) Plan(tg, null, "", "날짜 없음")
                        else { val a = o.copy(dueDate = sh(o.dueDate, op.days), startDate = sh(o.startDate, op.days))
                            Plan(tg, a, "마감 ${d(o.dueDate)} → ${d(a.dueDate)}", null) }
                    is DDayModel -> if (o.isEvent) {
                        val a = o.copy(startDate = sh(o.startDate, op.days), dday = sh(o.dday, op.days) ?: o.dday)
                        val a2 = a.copy(note = EventZones.applyMemo(a.note, EventZones.memoLine(a.startDate, a.startTime, a.timeZone)))
                        Plan(tg, a2, "시작 ${d(o.startDate ?: o.dday)} → ${d(a.startDate ?: a.dday)}", null)
                    } else {
                        val a = o.copy(dday = sh(o.dday, op.days) ?: o.dday)
                        Plan(tg, a, "날짜 ${d(o.dday)} → ${d(a.dday)}", null)
                    }
                    else -> Plan(tg, null, "", "해당 없음")
                }
            }
            is Op.SetTime -> {
                val nt = op.time?.takeIf { it.isNotBlank() }
                when (val o = tg.orig) {
                    is TaskModel -> when {
                        o.dueDate.isNullOrBlank() -> Plan(tg, null, "", "날짜 없음")
                        o.dueTime == nt -> Plan(tg, null, "", "이미 같음")
                        else -> Plan(tg, o.copy(dueTime = nt), "시간 ${t(o.dueTime)} → ${t(nt)}", null)
                    }
                    is ChecklistModel -> when {
                        o.dueDate.isNullOrBlank() -> Plan(tg, null, "", "날짜 없음")
                        o.dueTime == nt -> Plan(tg, null, "", "이미 같음")
                        else -> Plan(tg, o.copy(dueTime = nt), "시간 ${t(o.dueTime)} → ${t(nt)}", null)
                    }
                    is DDayModel -> when {
                        !o.isEvent -> Plan(tg, null, "", "D-Day 는 시간 없음")
                        o.startTime == nt -> Plan(tg, null, "", "이미 같음")
                        nt == null -> Plan(tg, o.copy(startTime = null, endTime = null,
                            note = EventZones.applyMemo(o.note, EventZones.memoLine(o.startDate, null, o.timeZone))),
                            "시간 ${t(o.startTime)} → 종일", null)
                        else -> runCatching {
                            // 일정 길이 유지: 기존 시작~종료 간격만큼 종료를 같이 옮김 (종일이었으면 1시간)
                            val sd = LocalDate.parse(o.startDate ?: o.dday)
                            val ed = LocalDate.parse(o.dday)
                            val mins = if (o.startTime != null && o.endTime != null)
                                java.time.Duration.between(LocalDateTime.of(sd, LocalTime.parse(o.startTime)),
                                    LocalDateTime.of(ed, LocalTime.parse(o.endTime))).toMinutes().coerceAtLeast(0)
                            else 60L
                            val ns = LocalDateTime.of(sd, LocalTime.parse(nt))
                            val ne = ns.plusMinutes(mins)
                            val a = o.copy(startTime = nt, endTime = ne.toLocalTime().toString().take(5),
                                dday = ne.toLocalDate().toString())
                            Plan(tg, a.copy(note = EventZones.applyMemo(a.note, EventZones.memoLine(a.startDate, a.startTime, a.timeZone))),
                                "시간 ${t(o.startTime)} → ${t(nt)}~${t(a.endTime)}", null)
                        }.getOrElse { Plan(tg, null, "", "날짜·시간 형식 오류") }
                    }
                    else -> Plan(tg, null, "", "해당 없음")
                }
            }
            is Op.Delete -> Plan(tg, Del(tg.orig), "휴지통으로", null)
            is Op.SetDate -> {
                val nd = runCatching { LocalDate.parse(op.date) }.getOrNull() ?: return Plan(tg, null, "", "날짜 형식 오류")
                fun gap(from: String?): Long? = from?.let { runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(it), nd) }.getOrNull() }
                when (val o = tg.orig) {
                    is TaskModel -> if (o.dueDate == op.date) Plan(tg, null, "", "이미 같음") else {
                        val g = gap(o.dueDate)
                        val a = o.copy(dueDate = op.date, startDate = if (g != null) sh(o.startDate, g.toInt()) else o.startDate)
                        Plan(tg, a, "마감 ${d(o.dueDate)} → ${d(a.dueDate)}", null)
                    }
                    is ChecklistModel -> if (o.dueDate == op.date) Plan(tg, null, "", "이미 같음") else {
                        val g = gap(o.dueDate)
                        val a = o.copy(dueDate = op.date, startDate = if (g != null) sh(o.startDate, g.toInt()) else o.startDate)
                        Plan(tg, a, "마감 ${d(o.dueDate)} → ${d(a.dueDate)}", null)
                    }
                    is DDayModel -> if (o.isEvent) {
                        val g = gap(o.startDate ?: o.dday)?.toInt() ?: 0
                        if (g == 0) Plan(tg, null, "", "이미 같음") else {
                            val a = o.copy(startDate = sh(o.startDate ?: o.dday, g), dday = sh(o.dday, g) ?: o.dday)
                            Plan(tg, a.copy(note = EventZones.applyMemo(a.note, EventZones.memoLine(a.startDate, a.startTime, a.timeZone))),
                                "시작 ${d(o.startDate ?: o.dday)} → ${d(a.startDate)}", null)
                        }
                    } else if (o.dday == op.date) Plan(tg, null, "", "이미 같음")
                    else Plan(tg, o.copy(dday = op.date), "날짜 ${d(o.dday)} → ${d(op.date)}", null)
                    else -> Plan(tg, null, "", "해당 없음")
                }
            }
            is Op.ReplaceTitle -> {
                val nt = runCatching { op.find.replace(tg.title, op.replace) }.getOrElse { return Plan(tg, null, "", "바꿀 내용 형식 오류") }.trim()
                when {
                    nt == tg.title -> Plan(tg, null, "", "바뀌는 부분 없음")
                    nt.isEmpty() -> Plan(tg, null, "", "제목이 비게 됨")
                    else -> {
                        val a: Any = when (val o = tg.orig) {
                            is TaskModel -> o.copy(title = nt)
                            is ChecklistModel -> o.copy(title = nt)
                            is DDayModel -> o.copy(title = nt)
                            else -> return Plan(tg, null, "", "해당 없음")
                        }
                        Plan(tg, a, "→ $nt", null)
                    }
                }
            }
            is Op.AppendNote -> {
                val add = op.text.trim()
                if (add.isEmpty()) return Plan(tg, null, "", "덧붙일 내용 없음")
                fun join(n: String) = when { n.isBlank() -> add; op.front -> "$add\n$n"; else -> "$n\n$add" }
                when (val o = tg.orig) {
                    is TaskModel -> if (o.note.contains(add)) Plan(tg, null, "", "이미 들어 있음")
                        else Plan(tg, o.copy(note = join(o.note)), "메모 ${if (op.front) "앞" else "뒤"}에 추가", null)
                    is ChecklistModel -> if (o.note.contains(add)) Plan(tg, null, "", "이미 들어 있음")
                        else Plan(tg, o.copy(note = join(o.note)), "메모 ${if (op.front) "앞" else "뒤"}에 추가", null)
                    is DDayModel -> if (o.note.contains(add)) Plan(tg, null, "", "이미 들어 있음") else {
                        // 현지 일정 자동 메모 줄은 맨 끝에 유지
                        val base = EventZones.applyMemo(o.note, null)
                        val n = if (o.isEvent) EventZones.applyMemo(join(base), EventZones.memoLine(o.startDate, o.startTime, o.timeZone)) else join(o.note)
                        Plan(tg, o.copy(note = n), "메모 ${if (op.front) "앞" else "뒤"}에 추가", null)
                    }
                    else -> Plan(tg, null, "", "해당 없음")
                }
            }
            is Op.SetDone -> when (val o = tg.orig) {
                is TaskModel -> if (o.isDone == op.done) Plan(tg, null, "", "이미 같음")
                    else Plan(tg, o.copy(isDone = op.done, completedAt = if (op.done) now else null),
                        if (op.done) "완료로" else "미완료로", null)
                is ChecklistModel -> if (o.isDone == op.done) Plan(tg, null, "", "이미 같음")
                    else Plan(tg, o.copy(isDone = op.done, completedAt = if (op.done) now else null),
                        if (op.done) "완료로" else "미완료로", null)
                else -> Plan(tg, null, "", "날짜로 자동 처리")
            }
        }
    }

    /** 되돌리기 묶음: 바꾸기 전 객체들 */
    data class Undo(val label: String, val before: List<Any>, val deleted: List<Pair<String, Long>> = emptyList()) {
        val isEmpty get() = before.isEmpty() && deleted.isEmpty()
    }
}
