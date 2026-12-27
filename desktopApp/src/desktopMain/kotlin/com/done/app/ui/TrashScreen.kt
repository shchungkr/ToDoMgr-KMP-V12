package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.done.app.data.TrashEntry
import com.done.app.data.TrashStore
import kotlinx.coroutines.launch

/** 휴지통: 삭제한 항목을 30일간 보관. 복구(원래 카테고리·날짜 그대로) 또는 완전삭제. */
@Composable
/** onChanged 의 인자: 복구 후 캘린더 반영 실패 시 화면 메시지로 알려 주는 콜백 */
fun TrashScreen(store: TrashStore?, onChanged: ((String) -> Unit) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val entries by (store?.entries ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<TrashEntry>()) })
        .collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<TrashEntry?>(null) }
    var message by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirmSelected by remember { mutableStateOf(false) }
    LaunchedEffect(entries) { selected = selected.intersect(entries.map { it.tid }.toSet()) }
    val dayMs = 24L * 60L * 60L * 1000L
    val dateFmt = remember { java.time.format.DateTimeFormatter.ofPattern("M.d(E) a h:mm", java.util.Locale.KOREAN) }

    LaunchedEffect(Unit) { store?.purgeExpired() }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("휴지통", style = AppType.title, modifier = Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                val allSel = selected.size == entries.size
                TextButton(onClick = { selected = if (allSel) emptySet() else entries.map { it.tid }.toSet() }) {
                    Text(if (allSel) "선택해제" else "전체선택")
                }
                TextButton(onClick = {
                    val targets = entries.filter { it.tid in selected }
                    scope.launch {
                        var ok = 0
                        targets.forEach { if (store?.restore(it) == true) ok++ }
                        selected = emptySet()
                        message = "${ok}개를 복구했어요"
                        if (ok > 0) onChanged { err -> message = "일정은 복구됐지만 캘린더 반영 실패: $err" }
                    }
                }, enabled = selected.isNotEmpty()) {
                    Text(if (selected.isEmpty()) "복구" else "복구(${selected.size})")
                }
                TextButton(onClick = { if (selected.isNotEmpty()) confirmSelected = true }, enabled = selected.isNotEmpty()) {
                    Text(if (selected.isEmpty()) "삭제" else "삭제(${selected.size})",
                        color = if (selected.isEmpty()) AppColors.textHint else AppColors.danger)
                }
                TextButton(onClick = { confirmEmpty = true }) { Text("비우기", color = AppColors.danger) }
            }
        }
        Text("삭제한 항목은 ${TrashStore.KEEP_DAYS}일 동안 보관돼요. 복구하면 원래 카테고리·날짜 그대로 다시 만들어지고, 첨부파일은 복구되지 않아요. 이 기기에만 보관돼요.",
            style = AppType.caption, color = AppColors.textHint)
        if (message.isNotEmpty()) Text(message, style = AppType.caption, color = AppColors.primary)

        if (entries.isEmpty()) {
            Text("휴지통이 비어 있어요", style = AppType.body, color = AppColors.textHint,
                modifier = Modifier.padding(top = 24.dp))
        }
        entries.sortedByDescending { it.deletedAt }.forEach { e ->
            val left = (TrashStore.KEEP_DAYS - (System.currentTimeMillis() - e.deletedAt) / dayMs).coerceAtLeast(0)
            val kind = when (e.type) { "task" -> "할일"; "checklist" -> "체크리스트"; "dday" -> if (e.data.optBoolean("isEvent")) "일정" else "D-Day"; else -> "메모" }
            val whenText = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(e.deletedAt),
                java.time.ZoneId.systemDefault()).format(dateFmt)
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Checkbox(checked = e.tid in selected,
                    onCheckedChange = { on -> selected = if (on) selected + e.tid else selected - e.tid })
                Text(kind, style = AppType.caption, color = AppColors.textSecondary, modifier = Modifier.width(72.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(e.title.ifBlank { "(제목 없음)" }, style = AppType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = buildString {
                        append("삭제 $whenText · ${left}일 남음")
                        e.data.optString("category").takeIf { it.isNotBlank() && it != "null" }?.let { append(" · $it") }
                        if (e.type == "checklist") append(" · 항목 ${e.items.length()}개")
                    }
                    Text(sub, style = AppType.caption, color = AppColors.textHint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    confirmDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("완전삭제", style = AppType.title) },
            text = { Text("\"${e.title.ifBlank { "(제목 없음)" }}\"을(를) 완전히 삭제할까요? 되돌릴 수 없어요.", style = AppType.body) },
            confirmButton = {
                Button(onClick = { store?.deletePermanently(e.tid); confirmDelete = null; onChanged {} },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) { Text("삭제", color = androidx.compose.ui.graphics.Color.White) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("취소") } }
        )
    }
    if (confirmSelected) {
        AlertDialog(
            onDismissRequest = { confirmSelected = false },
            title = { Text("선택 삭제", style = AppType.title) },
            text = { Text("선택한 ${selected.size}개 항목을 완전히 삭제할까요? 되돌릴 수 없어요.", style = AppType.body) },
            confirmButton = {
                Button(onClick = {
                    selected.toList().forEach { store?.deletePermanently(it) }
                    selected = emptySet(); confirmSelected = false; onChanged {}
                }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                    Text("삭제", color = androidx.compose.ui.graphics.Color.White)
                }
            },
            dismissButton = { TextButton(onClick = { confirmSelected = false }) { Text("취소") } }
        )
    }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("휴지통 비우기", style = AppType.title) },
            text = { Text("휴지통의 ${entries.size}개 항목을 모두 완전히 삭제할까요? 되돌릴 수 없어요.", style = AppType.body) },
            confirmButton = {
                Button(onClick = { store?.emptyAll(); confirmEmpty = false; onChanged {} },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) { Text("모두 삭제", color = androidx.compose.ui.graphics.Color.White) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("취소") } }
        )
    }
}
