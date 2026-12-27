package com.done.app.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.prefs.Preferences

/**
 * 할일·체크리스트를 구글 캘린더에 표시 (항목별 "캘린더에 표시"를 켠 것만, 앱 → 구글 한 방향)
 *  - 일정 ID 를 "tdmt<id>"/"tdmc<id>" 로 고정 → 안드로이드·데스크탑 어디서 올려도 같은 일정을 덮어써서 중복 없음
 *  - 가져오기는 이 ID 를 건너뜀 → 일정으로 되들어오지 않음
 *  - 완료하면 ☑ 로 바꿔 남김. 표시를 끄거나 항목을 지우면 구글에서도 지움
 *  - 바뀐 것만 올림(내용 비교). 올린 ID 목록은 저장해 두어 앱을 다시 켜도 끈 것·지운 것을 정리
 */
object GcalMirror {
    private val idsNode = Preferences.userRoot().node("com/done/todomgr/gcalmirror")
    private val mutex = Mutex()
    private val sent = HashMap<String, String>()   // 일정 ID → 마지막으로 올린 내용
    private var loaded = false

    suspend fun sync(taskRepo: DesktopTaskRepository, checklistRepo: DesktopChecklistRepository) = mutex.withLock {
        val svc = GoogleCalendar.service
        if (!svc.isConnected) return@withLock
        if (!loaded) {
            runCatching { idsNode.keys().forEach { sent[it] = "" } }   // 내용은 모름 → 다시 올림
            loaded = true
        }
        val from = LocalDate.now().minusDays(30).toString()
        val live = mutableSetOf<String>()

        taskRepo.getAll().filter { it.showInCalendar && (it.dueDate ?: "") >= from }.forEach { t ->
            val id = svc.mirrorId('t', t.id)
            val body = svc.mirrorBody(t.title, t.isDone, t.note, t.startDate, t.dueDate, t.dueTime) ?: return@forEach
            live += id
            val sig = body.toString()
            if (sent[id] != sig) svc.putMirror(id, body).onSuccess { sent[id] = sig; runCatching { idsNode.put(id, "1") } }
        }
        checklistRepo.getAll().filter { it.showInCalendar && (it.dueDate ?: "") >= from }.forEach { c ->
            val id = svc.mirrorId('c', c.id)
            val items = checklistRepo.getItems(c.id)
            val doneN = items.count { it.isDone }
            // 제목: ☐ 장보기 (3/7) · 설명: 하위 항목 목록 + 메모
            val list = items.joinToString("\n") { (if (it.isDone) "☑ " else "☐ ") + it.title }
            val note = listOf(list, c.note).filter { it.isNotBlank() }.joinToString("\n\n")
            val title = c.title + (if (items.isNotEmpty()) " ($doneN/${items.size})" else "")
            val body = svc.mirrorBody(title, c.isDone, note, c.startDate, c.dueDate, c.dueTime) ?: return@forEach
            live += id
            val sig = body.toString()
            if (sent[id] != sig) svc.putMirror(id, body).onSuccess { sent[id] = sig; runCatching { idsNode.put(id, "1") } }
        }
        // 표시를 끄거나 지운 항목 → 구글에서도 지움 (30일보다 오래된 건 그대로 둠)
        sent.keys.filter { it !in live }.toList().forEach { id ->
            val appId = id.drop(4).toLongOrNull()
            val stillOld = when {
                appId == null -> false
                id.startsWith("tdmt") -> taskRepo.getById(appId)?.let { it.showInCalendar && (it.dueDate ?: "") < from } ?: false
                else -> checklistRepo.getById(appId)?.let { it.showInCalendar && (it.dueDate ?: "") < from } ?: false
            }
            if (stillOld) { sent.remove(id); runCatching { idsNode.remove(id) } }
            else svc.deleteEvent(id).onSuccess { sent.remove(id); runCatching { idsNode.remove(id) } }
        }
        runCatching { idsNode.flush() }
    }
}
