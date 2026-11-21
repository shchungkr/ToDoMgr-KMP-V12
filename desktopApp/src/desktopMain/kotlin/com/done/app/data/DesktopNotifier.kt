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
    val ALL_OFFSETS = listOf(60, 30, 10, 5)
    /** 마감 알림 시점 (여러 개 선택, 기본 30분 전) */
    var dueOffsets: Set<Int>
        get() = prefs.get("due_offsets", "30").split(",").mapNotNull { it.trim().toIntOrNull() }
            .filter { it in ALL_OFFSETS }.toSet().ifEmpty { setOf(30) }
        set(v) = prefs.put("due_offsets", v.sortedDescending().joinToString(","))
    /** 미완료 알림을 마지막으로 처리한 날짜 (하루 한 번) */
    var lastDailyDate: String
        get() = prefs.get("last_daily_date", "")
        set(v) = prefs.put("last_daily_date", v)
    /** 창을 닫으면 트레이로 간다는 안내를 이미 보여줬는지 */
    var trayHintShown: Boolean
        get() = prefs.getBoolean("tray_hint_shown", false)
        set(v) = prefs.putBoolean("tray_hint_shown", v)
}

/**
 * 데스크탑 알림 스케줄러 (앱이 실행 중인 동안 1분마다 확인):
 *  - 미완료 알림: 매일 설정 시각에 오늘 할 일·체크리스트 중 미완료가 있으면 개수 안내 (하루 한 번)
 *  - 마감 알림: 날짜+시간이 있는 미완료 할 일·체크리스트를 마감 30분 전에 안내
 *    (30분이 안 남은 상태로 처음 보이면 마감 시각에 안내)
 */
class DesktopNotifier(
    private val taskRepo: DesktopTaskRepository,
    private val checklistRepo: DesktopChecklistRepository,
    private val notify: (title: String, message: String) -> Unit
) {
    private var job: Job? = null
    private var last: LocalDateTime = LocalDateTime.now()
    private val fired = mutableSetOf<String>()

    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                delay(30_000)
                runCatching { tick(LocalDateTime.now()) }
            }
        }
    }

    private suspend fun tick(now: LocalDateTime) {
        val tasks = taskRepo.getAll()
        val cls = checklistRepo.getAll()
        val s = DesktopNotifySettings

        // ── 미완료 알림
        val today = LocalDate.now().toString()
        val dailyAt = LocalDate.now().atTime(LocalTime.of(s.dailyHour.coerceIn(0, 23), s.dailyMinute.coerceIn(0, 59)))
        if (s.dailyEnabled && s.lastDailyDate != today && !now.isBefore(dailyAt)) {
            s.lastDailyDate = today
            fun isToday(due: String?, start: String?): Boolean = when {
                due.isNullOrBlank() && start.isNullOrBlank() -> false
                !start.isNullOrBlank() && !due.isNullOrBlank() -> today >= start && today <= due
                else -> due == today
            }
            val tt = tasks.filter { isToday(it.dueDate, it.startDate) }
            val tc = cls.filter { isToday(it.dueDate, it.startDate) }
            val total = tt.size + tc.size
            val done = tt.count { it.isDone } + tc.count { it.isDone }
            if (total > 0 && done < total)
                notify("오늘 할 일 확인 🌙", "오늘 ${total}건 중 ${done}건 완료, ${total - done}건이 남았어요")
        }

        // ── 마감 알림
        if (s.dueEnabled) {
            data class Due(val key: String, val title: String, val due: LocalDateTime, val kind: String)
            fun parse(d: String?, t: String?): LocalDateTime? {
                if (d.isNullOrBlank() || t.isNullOrBlank()) return null
                return runCatching { LocalDate.parse(d).atTime(LocalTime.parse(t)) }.getOrNull()
            }
            val dues = tasks.filter { !it.isDone }.mapNotNull { t ->
                parse(t.dueDate, t.dueTime)?.let { Due("t:${t.id}:$it", t.title, it, "할 일") }
            } + cls.filter { !it.isDone }.mapNotNull { c ->
                parse(c.dueDate, c.dueTime)?.let { Due("c:${c.id}:$it", c.title, it, "체크리스트") }
            }
            val offs = s.dueOffsets.sortedDescending()
            dues.forEach { d ->
                val hm = "%02d:%02d".format(d.due.hour, d.due.minute)
                // 선택한 시점마다 한 번씩
                offs.forEach { o ->
                    val key = "${d.key}:$o"
                    val at = d.due.minusMinutes(o.toLong())
                    if (key !in fired && at.isAfter(last) && !at.isAfter(now)) {
                        fired += key; fired += d.key
                        val w = if (o == 60) "1시간" else "${o}분"
                        notify("⏰ ${d.title}", "${d.kind} 마감 $w 전이에요 ($hm)")
                    }
                }
                // 선택한 시점을 모두 놓쳤으면(앱이 꺼져 있었거나 방금 추가) 마감 시각에 한 번
                if (d.key !in fired && d.due.isAfter(last) && !d.due.isAfter(now)) {
                    fired += d.key; notify("⏰ ${d.title}", "${d.kind} 마감 시간이에요 ($hm)")
                }
            }
        }
        last = now
    }
}

/**
 * 알림 보내기 창구: Main에서 실제 전송 함수를 연결하고, 설정 화면의 [테스트 알림] 등에서 사용.
 * macOS는 Java 트레이 알림이 잘 표시되지 않아(특히 IDE 실행) osascript로 알림센터에 직접 띄운다.
 */
object DesktopNotifyBus {
    var send: ((title: String, message: String) -> Unit)? = null

    val isMac: Boolean = System.getProperty("os.name").contains("Mac", ignoreCase = true)

    /** macOS 알림센터에 표시 (osascript). 실패하면 false */
    fun sendMac(title: String, message: String): Boolean = runCatching {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
        val script = "display notification \"${esc(message)}\" with title \"${esc(title)}\""
        val p = ProcessBuilder("osascript", "-e", script).redirectErrorStream(true).start()
        p.inputStream.readBytes()
        p.waitFor() == 0
    }.getOrDefault(false)
}
