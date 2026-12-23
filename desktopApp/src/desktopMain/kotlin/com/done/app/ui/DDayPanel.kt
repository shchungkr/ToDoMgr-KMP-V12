package com.done.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import com.done.app.model.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun DDayPanel(
    dday: DDayModel?,
    categories: List<String>,
    onDismiss: () -> Unit,
    isExpanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    onSave: (DDayModel) -> Unit,
    panelWidth: Dp = 340.dp,
    asEvent: Boolean = false,
    onDelete: ((DDayModel) -> Unit)? = null
) {
    val isEvent = asEvent || dday?.isEvent == true
    var title    by remember(dday?.id) { mutableStateOf(dday?.title ?: "") }
    var note     by remember(dday?.id) { mutableStateOf(dday?.note ?: "") }
    var ddayDate by remember(dday?.id) { mutableStateOf(
        dday?.dday ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    )}
    var evStartDate by remember(dday?.id) { mutableStateOf(dday?.takeIf { it.isEvent }?.eventStart
        ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))) }
    var evStartTime by remember(dday?.id) { mutableStateOf(dday?.startTime ?: "") }
    // 종료일 기본값 = 시작일, 종료시간 기본값 = 시작시간 + 1시간 (캘린더 등록 기본과 동일)
    var evEndDate   by remember(dday?.id) { mutableStateOf(dday?.takeIf { it.isEvent }?.dday
        ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))) }
    var evEndAuto   by remember(dday?.id) { mutableStateOf(dday?.takeIf { it.isEvent }?.endTime == null) }
    var evEndTime   by remember(dday?.id) { mutableStateOf(dday?.endTime ?: "") }
    var evErr       by remember(dday?.id) { mutableStateOf("") }
    // 일정 시간대: 새 일정은 기기 시간대, 기존 일정은 저장값(없으면 한국)
    var evZone      by remember(dday?.id) { mutableStateOf(
        if (dday?.isEvent == true) dday.zoneId else java.time.ZoneId.systemDefault().id) }
    var selCat   by remember(dday?.id) { mutableStateOf(dday?.category) }
    var titleErr by remember(dday?.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val isNew = dday == null
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    // 저장: 하단 저장 버튼과 상단 저장 아이콘에서 공용
    fun doSave() {
        if (title.isBlank()) { titleErr = true; return }
        if (isEvent) {
            val ed = evEndDate.ifBlank { evStartDate }
            val err = when {
                evStartDate.isBlank() -> "시작일을 선택해주세요"
                ed < evStartDate -> "종료일은 시작일보다 빠를 수 없어요"
                evStartTime.isNotBlank() && evEndTime.isNotBlank() && ed == evStartDate && evEndTime <= evStartTime ->
                    "종료시간은 시작시간보다 늦어야 해요"
                else -> ""
            }
            if (err.isNotEmpty()) { evErr = err; return }
            // 시간 지정 시 종료시간이 비어 있으면 시작 +1시간
            var finalEnd = ed; var finalEndTime: String? = null
            if (evStartTime.isNotBlank()) {
                if (evEndTime.isBlank()) { val (d2, t2) = plusOneHour(evStartDate, evStartTime); finalEnd = d2; finalEndTime = t2 }
                else finalEndTime = evEndTime
            }
            val ev = (dday ?: DDayModel(title = title.trim(), dday = finalEnd)).copy(
                title = title.trim(), dday = finalEnd, category = selCat,
                // 현지 일정이면 메모 끝에 "(서울 10:00, 시드니 12:00)" 자동 기록 (이전 자동 줄은 교체)
                note = com.done.app.util.EventZones.applyMemo(note.trim(),
                    com.done.app.util.EventZones.memoLine(evStartDate, evStartTime.ifBlank { null }, evZone)),
                isEvent = true, startDate = evStartDate,
                startTime = evStartTime.ifBlank { null }, endTime = finalEndTime,
                timeZone = evZone)
            onSave(ev)
            return
        }
        val result = dday?.copy(title = title.trim(), note = note.trim(),
            dday = ddayDate, category = selCat)
            ?: DDayModel(title = title.trim(), note = note.trim(),
                dday = ddayDate, category = selCat)
        onSave(result)
    }

    Box(modifier = Modifier.fillMaxHeight().width(panelWidth).background(AppColors.surface)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 헤더
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEvent) (if (isNew) "일정 추가" else "일정 편집") else (if (isNew) "D-Day 추가" else "D-Day 편집"),
                    style = AppType.title, modifier = Modifier.weight(1f))
                if (!isNew && onDelete != null) {
                    val isObjLocked = dday?.isLocked == true
                    IconButton(onClick = { if (!isObjLocked) showDeleteConfirm = true },
                        enabled = !isObjLocked, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, "삭제", modifier = Modifier.size(16.dp),
                            tint = if (dday?.isLocked == true) AppColors.danger.copy(alpha = 0.3f) else AppColors.danger)
                    }
                }
                IconButton(onClick = onToggleExpand, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (isExpanded) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowLeft,
                        "크기 조절", modifier = Modifier.size(16.dp), tint = AppColors.textHint
                    )
                }
                // 상단 저장 (편집창이 길어도 스크롤 없이 저장)
                IconButton(onClick = { doSave() }, enabled = true, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Check, "저장", modifier = Modifier.size(18.dp), tint = AppColors.primary)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, "닫기", modifier = Modifier.size(16.dp), tint = AppColors.textHint)
                }
            }
            HorizontalDivider(color = AppColors.border)

            // 제목
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("제목 *", style = AppType.label)
                val sug = rememberTitleSuggest()
                val pick: (TitleSuggestDesktop.Item) -> Unit = { s ->
                    title = s.title; titleErr = false
                    if (selCat.isNullOrBlank() && !s.category.isNullOrBlank()) selCat = s.category   // 카테고리가 비었으면 채움
                }
                OutlinedTextField(
                    value = title, onValueChange = { title = it; titleErr = false; sug.typed() },
                    placeholder = { Text(if (isEvent) "일정 이름" else "D-Day 제목", style = AppType.caption, color = AppColors.textHint) },
                    isError = titleErr, modifier = Modifier.fillMaxWidth().titleSuggestKeys(sug, title, pick), singleLine = true,
                    textStyle = AppType.body, shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
                TitleSuggestList(sug, title, pick)
                if (titleErr) Text("제목을 입력해주세요", style = AppType.caption, color = AppColors.danger)
            }

            // 메모
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("메모", style = AppType.label)
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    placeholder = { Text("메모 (선택)", style = AppType.caption, color = AppColors.textHint) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 80.dp),
                    textStyle = AppType.caption, maxLines = 3, shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
            }

            if (isEvent) {
                // 시작일 + 시작시간
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()) {
                    DatePickerField(evStartDate, {
                        val old = evStartDate; evStartDate = it; evErr = ""
                        if (it.isNotBlank() && (evEndDate.isBlank() || evEndDate == old || evEndDate < it)) evEndDate = it
                    }, label = "시작일", modifier = Modifier.weight(1f))
                    TimePickerField(evStartTime, {
                        evStartTime = it; evErr = ""
                        if (it.isBlank()) { evEndTime = ""; evEndAuto = true }
                        else if (evEndTime.isBlank() || evEndAuto) {
                            val (d2, t2) = plusOneHour(evStartDate, it)
                            evEndTime = t2; evEndAuto = true
                            if (evEndDate.isBlank() || evEndDate <= evStartDate) evEndDate = d2
                        }
                    }, modifier = Modifier.weight(1f),
                    info = timeInfo(title, evStartDate, evEndDate.ifBlank { evStartDate }, isEvent = true),
                    dialogTitle = "시작시간 선택",
                    // 시작시간을 고를 때 종료까지 걸리는 시간(30분·1시간·3시간, 기본 1시간)도 함께 → 종료 자동
                    onDuration = { dur ->
                        if (evStartTime.isNotBlank()) {
                            val (d2, t2) = plusMinutes(evStartDate, evStartTime, dur)
                            evEndTime = t2; evEndAuto = true
                            // 하루짜리 일정이면 종료일도 맞춤 (여러 날 일정으로 직접 정해 둔 종료일은 유지)
                            val nextDay = runCatching { java.time.LocalDate.parse(evStartDate).plusDays(1).toString() }.getOrDefault(d2)
                            if (evEndDate.isBlank() || evEndDate <= nextDay) evEndDate = d2
                        }
                    })
                }
                // 종료일 + 종료시간
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()) {
                    DatePickerField(evEndDate, { evEndDate = it; evErr = "" }, label = "종료일",
                        modifier = Modifier.weight(1f))
                    if (evStartTime.isNotBlank()) {
                        TimePickerField(evEndTime, { evEndTime = it; evEndAuto = it.isBlank(); evErr = "" }, modifier = Modifier.weight(1f),
                            info = timeInfo(title, evStartDate, evEndDate.ifBlank { evStartDate }, isEvent = true),
                            dialogTitle = "종료시간 선택")
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
                Text("기본값: 종료일 = 시작일, 종료시간 = 시작시간 + 1시간(시간 선택 창에서 30분·3시간으로 바꿀 수 있어요). 시작시간을 비우면 종일 일정이에요. 구글 캘린더에 자동 반영돼요.",
                    style = AppType.caption, color = AppColors.textHint)
                // 시간대 + 카테고리 (같은 줄, 각각 날짜 칸과 같은 폭)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("시간대", style = AppType.label)
                    var zoneExpanded by remember { mutableStateOf(false) }
                    Box {
                        Row(modifier = Modifier.fillMaxWidth().height(36.dp)
                            .background(AppColors.surface, RoundedCornerShape(6.dp))
                            .clickable { zoneExpanded = true }
                            .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(com.done.app.util.EventZones.label(evZone, evStartDate.ifBlank { null }),
                                style = AppType.body, maxLines = 1, softWrap = false,
                                color = AppColors.textPrimary, modifier = Modifier.weight(1f))
                            Text("▼", style = AppType.caption, color = AppColors.textHint)
                        }
                        DropdownMenu(expanded = zoneExpanded, onDismissRequest = { zoneExpanded = false }) {
                            val zopts = com.done.app.util.EventZones.options(evStartDate.ifBlank { null })
                            zopts.forEachIndexed { zi, z ->
                                // 주요 도시와 GMT 목록 사이 구분선
                                if (zi > 0 && com.done.app.util.EventZones.isGmt(z) && !com.done.app.util.EventZones.isGmt(zopts[zi - 1]))
                                    HorizontalDivider(color = AppColors.divider)
                                val devMark = if (z == java.time.ZoneId.systemDefault().id) " · 현재 위치" else ""
                                DropdownMenuItem(text = { Text(com.done.app.util.EventZones.label(z, evStartDate.ifBlank { null }) + devMark,
                                    style = AppType.body) },
                                    onClick = { evZone = z; zoneExpanded = false })
                            }
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("카테고리", style = AppType.label)
                    var catExpanded by remember { mutableStateOf(false) }
                    Box {
                        Row(modifier = Modifier.fillMaxWidth().height(36.dp)
                            .background(AppColors.surface, RoundedCornerShape(6.dp))
                            .clickable { catExpanded = true }
                            .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(selCat ?: "없음", style = AppType.body,
                                color = if (selCat != null) AppColors.textPrimary else AppColors.textHint,
                                modifier = Modifier.weight(1f))
                            Text("▼", style = AppType.caption, color = AppColors.textHint)
                        }
                        DropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                            DropdownMenuItem(text = { Text("없음", style = AppType.body) },
                                onClick = { selCat = null; catExpanded = false })
                            categories.forEach { cat ->
                                DropdownMenuItem(text = { Text(cat, style = AppType.body) },
                                    onClick = { selCat = cat; catExpanded = false })
                            }
                        }
                    }
                }
                }

                if (evErr.isNotEmpty()) Text(evErr, style = AppType.caption, color = AppColors.danger)
            } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    DatePickerField(
                        value = ddayDate, onValueChange = { ddayDate = it },
                        label = "D-Day 날짜", enabled = true, modifier = Modifier.fillMaxWidth())
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("카테고리", style = AppType.label)
                    var catExpanded by remember { mutableStateOf(false) }
                    Box {
                        Row(modifier = Modifier.fillMaxWidth().height(36.dp)
                            .background(AppColors.surface, RoundedCornerShape(6.dp))
                            .clickable { catExpanded = true }
                            .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(selCat ?: "없음", style = AppType.body,
                                color = if (selCat != null) AppColors.textPrimary else AppColors.textHint,
                                modifier = Modifier.weight(1f))
                            Text("▼", style = AppType.caption, color = AppColors.textHint)
                        }
                        DropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                            DropdownMenuItem(text = { Text("없음", style = AppType.body) },
                                onClick = { selCat = null; catExpanded = false })
                            categories.forEach { cat ->
                                DropdownMenuItem(text = { Text(cat, style = AppType.body) },
                                    onClick = { selCat = cat; catExpanded = false })
                            }
                        }
                    }
                }
            }

            }

            HorizontalDivider(color = AppColors.border)

            // 저장/취소
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text("취소", color = AppColors.textHint) }
                Button(onClick = { doSave() }, shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                    Text(if (isNew) "추가" else "저장", color = Color.White)
                }
            }
        }
        VerticalScrollbar(adapter = rememberScrollbarAdapter(scrollState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp),
            style = defaultScrollbarStyle().copy(
                unhoverColor = AppColors.scrollbarThumb.copy(alpha = 0.5f),
                hoverColor = AppColors.scrollbarThumb))
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("삭제 확인", style = AppType.title) },
            text  = { Text("\"${title}\"을(를) 삭제할까요?\n휴지통으로 이동하며 30일 안에 복구할 수 있어요.", style = AppType.body) },
            confirmButton = {
                Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(dday!!) },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                    Text("삭제", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("취소") }
            }
        )
    }
}

/** 시작 날짜/시간에 1시간을 더한 (날짜, 시간) — 자정을 넘으면 다음 날 */
internal fun plusOneHour(date: String, time: String): Pair<String, String> = runCatching {
    val dt = java.time.LocalDateTime.of(LocalDate.parse(date), java.time.LocalTime.parse(time)).plusHours(1)
    dt.toLocalDate().toString() to dt.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault(date to time)

/** 날짜·시간에 분을 더함 (자정을 넘으면 날짜도 넘어감) */
private fun plusMinutes(date: String, time: String, min: Int): Pair<String, String> = runCatching {
    val dt = java.time.LocalDateTime.of(java.time.LocalDate.parse(date), java.time.LocalTime.parse(time)).plusMinutes(min.toLong())
    dt.toLocalDate().toString() to dt.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault(date to time)
