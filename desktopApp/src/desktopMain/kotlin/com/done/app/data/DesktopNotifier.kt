package com.done.app.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.prefs.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 데스크탑 알림 설정 (설정 화면에서 변경, 기본값: 모두 켜짐 / 미완료 알림 20:00 — 안드로이드와 동일) */
object DesktopNotifySettings {
    private val prefs = Preferences.userRoot().node("com/done/todomgr/notify")
    var dailyEnabled: Boolean
        get() = prefs.getBoolean("daily_enabled", true)
        set(v) = prefs.putBoolean("daily_enabled", v)
    var dailyHour: Int
        get() = prefs.getInt("daily_hour", 20)
        set(v) = prefs.putInt("daily_hour", v)
    var dailyMinute: Int
        get() = prefs.getInt("daily_minute", 0)
        set(v) = prefs.putInt("daily_minute", v)
    var dueEnabled: Boolean
        get() = prefs.getBoolean("due_enabled", true)
        set(v) = prefs.putBoolean("due_enabled", v)
    /** 선택 가능한 마감 알림 시점(분 전) */
    /** 0 = 마감 시각, 음수 = 마감 후(지연) */
    const val OVERDUE_OFFSET = -30
    val ALL_OFFSETS = listOf(60, 30, 10, 5, 0, OVERDUE_OFFSET)
    /** 마감 알림 시점 (여러 개 선택, 기본 30분 전) */
    var dueOffsets: Set<Int>
        get() = prefs.get("due_offsets", "30").split(",").mapNotNull { it.trim().toIntOrNull() }
            .filter { it in ALL_OFFSETS }.toSet().ifEmpty { setOf(30) }
        set(v) = prefs.put("due_offsets", v.sortedDescending().joinToString(","))
    /** 미완료 알림을 마지막으로 처리한 날짜 (하루 한 번) */
    var lastDailyDate: String
        get() = prefs.get("last_daily_date", "")
        set(v) = prefs.put("last_daily_date", v)
    /** 알림 창(화면 구석 카드) 띄우기 — 기본 켜짐 */
    var popupEnabled: Boolean
        get() = prefs.getBoolean("popup_enabled", true)
        set(v) = prefs.putBoolean("popup_enabled", v)
    /** (Windows) 창 닫기 동작: true = 트레이로 숨기기, false = 작업표시줄로 최소화 */
    var closeToTray: Boolean
        get() = prefs.getBoolean("close_to_tray", true)
        set(v) = prefs.putBoolean("close_to_tray", v)
    /** 창을 닫으면 트레이로 간다는 안내를 이미 보여줬는지 */
    var trayHintShown: Boolean
        get() = prefs.getBoolean("tray_hint_shown", false)
        set(v) = prefs.putBoolean("tray_hint_shown", v)
}

/** 트레이에 보여줄 항목 (지연 또는 마감 임박) */
data class TrayItem(
    val key: String,            // "t:id" / "c:id"
    val kind: String,           // "할 일" / "체크리스트"
    val id: Long,
    val title: String,
    val due: LocalDateTime,
    val overdue: Boolean
)

/** 트레이 상태: 배지 숫자·메뉴 목록·깜빡임 요청 */
data class TrayStatus(
    val items: List<TrayItem> = emptyList(),     // 지연(먼저) + 임박
    val todayLeft: Int? = null,                  // 미완료 알림 시각 이후: 오늘 남은 개수
    val blinkSeq: Int = 0,                       // 값이 바뀌면 트레이 아이콘을 잠깐 깜빡임
    val alerts: List<TrayItem> = emptyList(),    // 이번에 알림 시점이 된 항목 (알림 창에 띄울 것)
    val dailyAlert: Int? = null                  // 이번에 미완료 알림 시각이 됨 → 오늘 남은 개수
) {
    val badge: Int get() = items.size
}

/**
 * 데스크탑 알림 (OS 알림 대신 트레이로만, 앱이 실행 중인 동안 30초마다 확인):
 *  - 마감 알림: 날짜+시간이 있는 미완료 할 일·체크리스트가 "임박"(선택한 가장 이른 시점 이후) 또는
 *    "지연"(마감 지남, 지연시를 고른 경우)이면 트레이 배지·메뉴에 표시. 고른 시점이 될 때마다 아이콘 깜빡임.
 *    완료하면 사라지고, [30분 후]를 누르면 30분 동안 숨김.
 *  - 미완료 알림: 매일 설정 시각에 오늘 남은 할 일이 있으면 아이콘 깜빡임 + 메뉴에 "오늘 남은 N건".
 */
class DesktopNotifier(
    private val taskRepo: DesktopTaskRepository,
    private val checklistRepo: DesktopChecklistRepository
) {
    private val _status = kotlinx.coroutines.flow.MutableStateFlow(TrayStatus())
    val status: kotlinx.coroutines.flow.StateFlow<TrayStatus> = _status

    private var job: Job? = null
    private var last: LocalDateTime = LocalDateTime.now()
    private val fired = mutableSetOf<String>()
    private val snoozed = mutableMapOf<String, LocalDateTime>()
    private var blink = 0
    @Volatile private var pendingRecheck = false

    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            // 앱 실행 직후: 지연 항목이 있으면 바로 표시 + 깜빡임
            runCatching { tick(LocalDateTime.now(), first = true) }
            while (isActive) {
                repeat(30) { if (pendingRecheck) return@repeat; delay(1_000) }
                pendingRecheck = false
                runCatching { tick(LocalDateTime.now(), first = false) }
            }
        }
    }

    /** 완료·미루기 직후 곧바로 다시 계산 */
    fun recheckSoon() { pendingRecheck = true }

    fun snooze(key: String, minutes: Long = 30) {
        snoozed[key] = LocalDateTime.now().plusMinutes(minutes)
        _status.value = _status.value.copy(items = _status.value.items.filterNot { it.key == key })
        recheckSoon()
    }

    private suspend fun tick(now: LocalDateTime, first: Boolean) {
        val tasks = taskRepo.getAll()
        val cls = checklistRepo.getAll()
        val s = DesktopNotifySettings
        var attention = false
        val newly = linkedMapOf<String, TrayItem>()   // 이번에 알림 시점이 된 항목
        var dailyAlert: Int? = null

        // ── 미완료 알림 (하루 한 번 깜빡임, 그 뒤로는 메뉴에 남은 개수 표시)
        val today = LocalDate.now().toString()
        val dailyAt = LocalDate.now().atTime(LocalTime.of(s.dailyHour.coerceIn(0, 23), s.dailyMinute.coerceIn(0, 59)))
        var todayLeft: Int? = null
        if (s.dailyEnabled && !now.isBefore(dailyAt)) {
            fun isToday(due: String?, start: String?): Boolean = when {
                due.isNullOrBlank() && start.isNullOrBlank() -> false
                !start.isNullOrBlank() && !due.isNullOrBlank() -> today >= start && today <= due
                else -> due == today
            }
            val left = tasks.count { !it.isDone && isToday(it.dueDate, it.startDate) } +
                cls.count { !it.isDone && isToday(it.dueDate, it.startDate) }
            todayLeft = left.takeIf { it > 0 }
            if (s.lastDailyDate != today) { s.lastDailyDate = today; if (left > 0) { attention = true; dailyAlert = left } }
        }

        // ── 마감 알림
        val items = mutableListOf<TrayItem>()
        if (s.dueEnabled) {
            fun parse(d: String?, t: String?): LocalDateTime? {
                if (d.isNullOrBlank() || t.isNullOrBlank()) return null
                return runCatching { LocalDate.parse(d).atTime(LocalTime.parse(t)) }.getOrNull()
            }
            val offs = s.dueOffsets
            val earliest = offs.filter { it > 0 }.maxOrNull() ?: 0          // 가장 이른 사전 시점(분)
            val showOverdue = DesktopNotifySettings.OVERDUE_OFFSET in offs
            val all = tasks.filter { !it.isDone }.mapNotNull { t ->
                parse(t.dueDate, t.dueTime)?.let { TrayItem("t:${t.id}", "할 일", t.id, t.title, it, it.isBefore(now)) }
            } + cls.filter { !it.isDone }.mapNotNull { c ->
                parse(c.dueDate, c.dueTime)?.let { TrayItem("c:${c.id}", "체크리스트", c.id, c.title, it, it.isBefore(now)) }
            }
            all.forEach { it2 ->
                val until = snoozed[it2.key]
                if (until != null && now.isBefore(until)) return@forEach
                var snoozeEnded = false
                if (until != null) { snoozed.remove(it2.key); snoozeEnded = true }   // 미루기 끝 → 다시 표시
                val show = if (it2.overdue) {
                    // 지연: 지연시 선택 + 마감 다음날 자정까지만 (오래 방치된 항목은 제외)
                    showOverdue && now.isBefore(it2.due.toLocalDate().plusDays(2).atStartOfDay())
                } else !now.isBefore(it2.due.minusMinutes(earliest.toLong()))
                if (!show) return@forEach
                items += it2
                if (snoozeEnded) { attention = true; newly[it2.key] = it2 }
                // 고른 시점을 지날 때마다 깜빡임 (앱 실행 직후 지연 항목도)
                offs.forEach { o ->
                    val at = it2.due.minusMinutes(o.toLong())
                    val k = "${it2.key}:${it2.due}:$o"
                    if (k !in fired && at.isAfter(last) && !at.isAfter(now)) { fired += k; attention = true; newly[it2.key] = it2 }
                }
                if (first && it2.overdue) { attention = true; newly[it2.key] = it2 }
            }
        }
        last = now
        if (attention) blink++
        _status.value = TrayStatus(
            items = items.sortedWith(compareByDescending<TrayItem> { it.overdue }.thenBy { it.due }),
            todayLeft = todayLeft, blinkSeq = blink,
            alerts = if (attention) newly.values.sortedWith(compareByDescending<TrayItem> { it.overdue }.thenBy { it.due }) else emptyList(),
            dailyAlert = if (attention) dailyAlert else null)
    }
}
