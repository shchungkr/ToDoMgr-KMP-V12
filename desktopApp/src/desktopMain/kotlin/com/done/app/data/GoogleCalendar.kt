package com.done.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 앱 전체에서 공유하는 구글 캘린더 서비스 인스턴스 */
object GoogleCalendar {
    val service: GoogleCalendarService by lazy { GoogleCalendarService() }

    /**
     * 구글 캘린더 연결 안내 요청 — 연결이 안 된 상태에서 일정을 저장하거나 동기화할 때 사유 문구를 넣으면
     * 화면(GoogleReconnectPrompt)이 "연결" 창을 띄움. 이미 연결돼 있으면 무시
     */
    val connectRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    fun requestConnect(reason: String) { if (!service.isConnected) connectRequest.value = reason }
    /** 연결(다시 연결 포함)에 성공한 뒤 호출 — 앱에만 있던 일정을 캘린더에 올림 (Main 에서 지정) */
    @Volatile var onConnected: (() -> Unit)? = null

    /** 패널이 닫혀도 끝까지 실행되는 앱 범위 코루틴 (캘린더 반영용) */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 오늘 메뉴 범위(오늘 ~ 이후 3주간 끝) */
    fun todayMenuRange(): Pair<java.time.LocalDate, java.time.LocalDate> {
        val today = java.time.LocalDate.now()
        val thisSunday = if (today.dayOfWeek == java.time.DayOfWeek.SUNDAY) today
            else today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.SUNDAY))
        return today to thisSunday.plusWeeks(4)
    }

    data class ImportResult(val added: Int, val updated: Int, val total: Int, val dupes: Int = 0)

    /**
     * 구글 캘린더 일정을 앱 일정으로 가져온다 (오늘 메뉴 범위).
     * - 같은 구글 일정 ID가 이미 있으면 제목·메모·날짜·시간만 갱신 (카테고리·완료 등 앱에서 정한 값은 유지)
     * - 없으면 새 일정으로 추가. 구글에서 지워진 일정은 앱에서 지우지 않음
     */
    suspend fun importEvents(repo: DesktopDDayRepository): Result<ImportResult> {
        val (from, to) = todayMenuRange()
        val list = service.listEvents(from, to).getOrElse { return Result.failure(it) }
        return runCatching {
            val allEvents = repo.getAll().filter { it.isEvent }
            val existing = allEvents.filter { !it.googleEventId.isNullOrBlank() }.associateBy { it.googleEventId }
            val googleIds = list.map { it.id }.toSet()
            val claimed = mutableSetOf<Long>()
            var added = 0; var updated = 0; var dupes = 0
            // 같은 일정인지: 제목·시작일·시작시각이 같으면 같은 일정으로 봄
            fun same(e: com.done.app.model.DDayModel, g: GoogleCalendarService.GEvent) = e.title.trim() == g.title.trim() &&
                e.eventStart == g.startDate && (e.startTime ?: "") == (g.startTime ?: "")
            var nextId = System.currentTimeMillis()
            list.filterNot { service.isMirrorId(it.id) }.forEach { g ->   // 할일·체크리스트에서 올린 건 가져오지 않음
                val cur = existing[g.id]
                if (cur != null) claimed += cur.id
                // 연결 id 가 없는(또는 구글에서 사라진 id 를 가진) 같은 내용의 앱 일정 → 새로 만들지 않고 연결만
                val twin = if (cur != null) null else allEvents.firstOrNull {
                    it.id !in claimed && same(it, g) && (it.googleEventId.isNullOrBlank() || it.googleEventId !in googleIds)
                }
                if (cur == null && twin != null) {
                    claimed += twin.id
                    repo.update(twin.copy(googleEventId = g.id))
                    updated++
                } else if (cur == null && allEvents.any { same(it, g) }) {
                    // 앱에는 이미 있고 구글 캘린더 쪽에 같은 일정이 두 개 있는 경우 → 가져오지 않음
                    dupes++
                } else if (cur != null) {
                    val changed = cur.title != g.title || cur.note != (g.note ?: "") ||
                        cur.eventStart != g.startDate || cur.dday != g.endDate ||
                        (cur.startTime ?: "") != (g.startTime ?: "") || (cur.endTime ?: "") != (g.endTime ?: "") ||
                        (g.startTime != null && cur.zoneId != (g.timeZone ?: cur.zoneId))
                    if (changed) {
                        repo.update(cur.copy(title = g.title, note = g.note ?: "", isEvent = true,
                            startDate = g.startDate, dday = g.endDate, startTime = g.startTime, endTime = g.endTime,
                            timeZone = if (g.startTime != null) g.timeZone ?: cur.timeZone else cur.timeZone))
                        updated++
                    }
                } else {
                    val id = nextId++
                    repo.insert(com.done.app.model.DDayModel(
                        id = id, title = g.title, note = g.note ?: "", dday = g.endDate,
                        createdAt = id, updatedAt = id,
                        isEvent = true, startDate = g.startDate, startTime = g.startTime,
                        endTime = g.endTime, googleEventId = g.id,
                        timeZone = if (g.startTime != null) g.timeZone else null))
                    added++
                }
            }
            ImportResult(added, updated, list.size, dupes)
        }
    }
}
