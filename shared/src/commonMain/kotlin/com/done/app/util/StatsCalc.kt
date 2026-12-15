package com.done.app.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 통계 계산용 입력 한 건 (할일/체크리스트/D-Day 공통). D-Day는 dueDate 에 D-Day 날짜를 넣는다. */
data class StatItem(
    val kind: String,
    val isDone: Boolean,
    val dueDate: String?,
    val dueTime: String? = null,
    val completedAt: Long? = null,
    val category: String? = null,
    val title: String = "",
    val id: Long = 0L
)

/** 통계 목록에서 넘어온 항목 필터: 홈 화면에서 이 항목들만 보여준다 */
data class StatsListFilter(
    val label: String,
    val taskIds: Set<Long>,
    val checklistIds: Set<Long>,
    val ddayIds: Set<Long>
)

/** 종류/카테고리 한 줄: 전체·완료·지연(미완료+마감 경과)·기한초과(완료했지만 마감 이후에 끝낸 건) */
data class StatRow(val label: String, val total: Int, val done: Int, val overdue: Int, val lateDone: Int)

/** 주간운동 한 줄: 개수와 전체 대비 백분율 */
data class CountRow(val label: String, val count: Int, val percent: Int)

data class StatsResult(
    val rangeText: String,
    val byKind: List<StatRow>,
    val byCategory: List<StatRow>,
    val exerciseTotal: Int,
    val byWeekday: List<CountRow>,
    val byActivity: List<CountRow>,
    /** 기한초과 대상: 마감 후 완료한 건 + 마감이 지났는데 아직 미완료인 건 (마감일순) */
    val lateItems: List<StatItem> = emptyList(),
    /** 잔여 대상: 미완료 항목 전체 (마감일순, 마감 없는 항목은 맨 뒤) */
    val openItems: List<StatItem> = emptyList()
)

object StatsCalc {
    const val KIND_TASK = "할일"
    const val KIND_CHECKLIST = "체크리스트"
    const val KIND_DDAY = "D-Day"
    const val KIND_EVENT = "일정"
    val WEEKDAYS = listOf("월", "화", "수", "목", "금", "토", "일")

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val SHOW = DateTimeFormatter.ofPattern("yyyy.MM.dd")
    // 하위항목 메모 형식: "월 등산 5.5Km" — 요일 + 운동종류(+ 분량·단위는 통계에서 제외)
    private val EXERCISE = Regex("""^(?:\d{2}\.\d{1,2}\.\d{1,2}\()?(월|화|수|목|금|토|일)\)?[· ](.+?)(?:[· ]\d+(?:\.\d+)?(?:Km|시간|분|회)?)?$""")

    fun pct(n: Int, d: Int): Int = if (d <= 0) 0 else Math.round(n * 100.0 / d).toInt()

    private fun parse(s: String?): LocalDate? =
        if (s.isNullOrBlank()) null else runCatching { LocalDate.parse(s, DATE) }.getOrNull()

    /** 기본보기 범위: "all" → null(제한 없음), "this_year" → 올해 1/1~12/31, 그 외 전월 1일 ~ 익월 말일 */
    fun range(viewRange: String, today: LocalDate = LocalDate.now()): Pair<LocalDate, LocalDate>? {
        if (viewRange == "all") return null
        if (viewRange == "this_year") return LocalDate.of(today.year, 1, 1) to LocalDate.of(today.year, 12, 31)
        val from = today.withDayOfMonth(1).minusMonths(1)
        val to = today.withDayOfMonth(1).plusMonths(2).minusDays(1)
        return from to to
    }

    /** 앱의 목록 필터와 동일: 날짜 없거나 해석 불가 → 포함 */
    fun inRange(date: String?, r: Pair<LocalDate, LocalDate>?): Boolean {
        if (r == null) return true
        val d = parse(date) ?: return true
        return !d.isBefore(r.first) && !d.isAfter(r.second)
    }

    fun isOverdue(i: StatItem, now: java.time.LocalDateTime = java.time.LocalDateTime.now()): Boolean {
        if (i.isDone) return false
        val d = parse(i.dueDate) ?: return false
        val t = i.dueTime
        if (!t.isNullOrBlank()) {
            val p = t.split(":")
            val h = p.getOrNull(0)?.toIntOrNull() ?: 0
            val m = p.getOrNull(1)?.toIntOrNull() ?: 0
            return java.time.LocalDateTime.of(d, java.time.LocalTime.of(h.coerceIn(0, 23), m.coerceIn(0, 59))).isBefore(now)
        }
        return d.isBefore(now.toLocalDate())
    }

    /** 완료했지만 마감일이 지난 뒤에 완료한 건 */
    fun isLateDone(i: StatItem): Boolean {
        if (!i.isDone) return false
        val due = parse(i.dueDate) ?: return false
        val at = i.completedAt ?: return false
        val doneDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
        return doneDate.isAfter(due)
    }

    private fun row(label: String, list: List<StatItem>, now: java.time.LocalDateTime) = StatRow(
        label = label, total = list.size, done = list.count { it.isDone },
        overdue = list.count { isOverdue(it, now) }, lateDone = list.count { isLateDone(it) })

    fun toFilter(label: String, list: List<StatItem>) = StatsListFilter(
        label = label,
        taskIds = list.filter { it.kind == KIND_TASK }.map { it.id }.toSet(),
        checklistIds = list.filter { it.kind == KIND_CHECKLIST }.map { it.id }.toSet(),
        ddayIds = list.filter { it.kind == KIND_DDAY || it.kind == KIND_EVENT }.map { it.id }.toSet())

    /** 기한초과 대상 목록에서 종류(또는 카테고리) 한 줄에 해당하는 항목만 */
    fun lateFor(res: StatsResult, label: String, byCategory: Boolean): List<StatItem> =
        pick(res.lateItems, label, byCategory)

    /** 잔여(미완료) 항목 중 종류(또는 카테고리) 한 줄에 해당하는 항목만 */
    fun openFor(res: StatsResult, label: String, byCategory: Boolean): List<StatItem> =
        pick(res.openItems, label, byCategory)

    private fun pick(list: List<StatItem>, label: String, byCategory: Boolean): List<StatItem> = when {
        !byCategory && label == "전체" -> list
        !byCategory -> list.filter { it.kind == label }
        else -> list.filter { (it.category?.takeIf { c -> c.isNotBlank() } ?: "미지정") == label }
    }

    /** 주간운동 메모 → (요일, 운동종류). 형식이 안 맞으면 null */
    fun parseExercise(memo: String?): Pair<String, String>? {
        val m = EXERCISE.find(memo?.trim() ?: return null) ?: return null
        val kind = m.groupValues[2].trim()
        return if (kind.isEmpty()) null else m.groupValues[1] to kind
    }

    fun compute(items: List<StatItem>, exerciseMemos: List<String?>, viewRange: String,
                categoryOrder: List<String> = emptyList(),
                today: LocalDate = LocalDate.now()): StatsResult {
        val r = range(viewRange, today)
        val now = java.time.LocalDateTime.now()
        val list = items.filter { inRange(it.dueDate, r) }

        val kinds = listOf(KIND_TASK, KIND_CHECKLIST, KIND_DDAY, KIND_EVENT)
        val byKind = kinds.map { k -> row(k, list.filter { it.kind == k }, now) } + row("전체", list, now)

        val byCat = list.groupBy { it.category?.takeIf { c -> c.isNotBlank() } ?: "미지정" }
            .map { (c, l) -> row(c, l, now) }
            // 좌측 메뉴와 같은 순서: 미지정 → 카테고리(메뉴 순) → 그 외(이름순)
            .sortedWith(compareBy<StatRow> {
                when {
                    it.label == "미지정" -> -1
                    categoryOrder.indexOf(it.label) >= 0 -> categoryOrder.indexOf(it.label)
                    else -> Int.MAX_VALUE
                }
            }.thenBy { it.label })

        val parsed = exerciseMemos.mapNotNull { parseExercise(it) }
        val total = parsed.size
        val wd = WEEKDAYS.map { d -> val n = parsed.count { it.first == d }; CountRow(d, n, pct(n, total)) }
        val act = parsed.groupBy { it.second }
            .map { (k, l) -> CountRow(k, l.size, pct(l.size, total)) }
            .sortedWith(compareByDescending<CountRow> { it.count }.thenBy { it.label })

        val rangeText = when {
            r == null -> "전체 기간"
            viewRange == "this_year" -> "${today.year}년 (${r.first.format(SHOW)} ~ ${r.second.format(SHOW)})"
            else -> "${r.first.format(SHOW)} ~ ${r.second.format(SHOW)} (전월1일-익월말)"
        }
        val late = list.filter { isOverdue(it, now) || isLateDone(it) }
            .sortedWith(compareBy<StatItem> { it.dueDate ?: "" }.thenBy { it.title })
        val open = list.filter { !it.isDone }
            .sortedWith(compareBy<StatItem> { it.dueDate ?: "9999-99-99" }.thenBy { it.title })
        return StatsResult(rangeText, byKind, byCat, total, wd, act, late, open)
    }
}


/** 주간운동 주별 집계 입력: 한 개의 '주간운동' 체크리스트 */
data class WeekEntry(val startDate: String?, val dueDate: String?, val doneCount: Int)

/** 주간운동 주별 리포트: 라벨은 "26년 10월2주" 형식 */
data class WeeklyReport(
    val firstWeek: String,
    val lastWeek: String,
    val weekCount: Int,
    /** 기본 횟수(3회) 미만인 주 — 체크리스트가 없는 주 포함, 주 순서대로 */
    val under: List<String>,
    /** 기본 횟수(3회) 초과인 주 (정확히 3회는 목표 달성이라 제외) */
    val over: List<String>
)

object WeeklyExerciseCalc {
    const val BASE = 3

    /** 월요일 시작 주. 라벨의 월/주차는 그 주 목요일 기준 (예: 2026-10-05 주 → 26년 10월1주) */
    fun weekLabel(monday: LocalDate): String {
        val thu = monday.plusDays(3)
        return "${thu.year % 100}년 ${thu.monthValue}월${(thu.dayOfMonth - 1) / 7 + 1}주"
    }


    /** 주간운동 체크리스트 여부: "주간운동" 또는 "주간운동·11-2" 형식 */
    fun isWeeklyExercise(title: String?): Boolean = title == "주간운동" || title?.startsWith("주간운동·") == true

    /** 주간운동 생성 이름: "주간운동·11-2" (그 주 목요일 기준 월-주차, 통계 주 라벨과 같은 규칙) */
    fun exerciseTitle(monday: LocalDate): String {
        val thu = monday.plusDays(3)
        return "주간운동·${thu.monthValue}-${(thu.dayOfMonth - 1) / 7 + 1}"
    }

    /** 날짜 문자열(yyyy-MM-dd)이 속한 주의 월요일 */
    fun weekMondayOf(date: String?): LocalDate? =
        date?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { monday(it) }

    /** 같은 주(월~일)의 주간운동 중복 여부: 시작일(없으면 마감일) 기준 */
    fun isSameWeek(aStart: String?, aDue: String?, bStart: String?, bDue: String?): Boolean {
        val a = weekMondayOf(aStart?.takeIf { it.isNotBlank() } ?: aDue) ?: return false
        val b = weekMondayOf(bStart?.takeIf { it.isNotBlank() } ?: bDue) ?: return false
        return a == b
    }

    /** 자동 이름("주간운동·11-2")이면 실제 시작일(없으면 마감일) 주차로 다시 맞춘다. 그 외 이름은 그대로 */
    fun autoTitle(title: String, start: String?, due: String?): String {
        if (!Regex("""^주간운동·\d{1,2}-\d$""").matches(title)) return title
        val mon = weekMondayOf(start?.takeIf { it.isNotBlank() } ?: due) ?: return title
        return exerciseTitle(mon)
    }

    private fun monday(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - 1).toLong())

    fun compute(entries: List<WeekEntry>, today: LocalDate = LocalDate.now()): WeeklyReport? {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val byWeek = sortedMapOf<LocalDate, Int>()
        for (e in entries) {
            val d = runCatching { LocalDate.parse((e.startDate?.takeIf { it.isNotBlank() } ?: e.dueDate) ?: "", fmt) }.getOrNull() ?: continue
            val m = monday(d)
            byWeek[m] = (byWeek[m] ?: 0) + e.doneCount
        }
        if (byWeek.isEmpty()) return null
        val first = byWeek.firstKey()
        val lastDone = monday(today).minusWeeks(1)      // 진행 중인 이번 주는 제외
        val last = lastDone
        if (last.isBefore(first)) return null
        val under = mutableListOf<String>()
        val over = mutableListOf<String>()
        var w = first; var n = 0
        while (!w.isAfter(last)) {
            n++
            val c = byWeek[w] ?: 0          // 체크리스트 없는 주 = 0회 → 3회 미만에 통합
            if (c < BASE) under += weekLabel(w) else if (c > BASE) over += weekLabel(w)
            w = w.plusWeeks(1)
        }
        return WeeklyReport(weekLabel(first), weekLabel(last), n, under, over)
    }
}
