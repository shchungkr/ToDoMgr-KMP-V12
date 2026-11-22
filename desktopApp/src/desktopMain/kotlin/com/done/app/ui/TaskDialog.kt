package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import com.done.app.model.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// ─────────────────────────────────────────────
// 공통 입력 섹션
// ─────────────────────────────────────────────
@Composable
fun FormField(label: String, modifier: Modifier = Modifier, showLabel: Boolean = true, content: @Composable () -> Unit) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showLabel) Text(label, style = AppType.label)
        content()
    }
}

@Composable
fun AppTextField(value: String, onValueChange: (String) -> Unit,
                 placeholder: String = "", isError: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        placeholder = { Text(placeholder, style = AppType.caption, color = AppColors.textHint) },
        isError = isError, modifier = Modifier.fillMaxWidth(),
        singleLine = true, textStyle = AppType.body,
        shape = RoundedCornerShape(6.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AppColors.primary,
            unfocusedBorderColor = AppColors.border,
            errorBorderColor = AppColors.danger))
}

// ─────────────────────────────────────────────
// 날짜 피커
// ─────────────────────────────────────────────
@Composable
fun DatePickerField(value: String, onValueChange: (String) -> Unit,
                    label: String = "마감일", enabled: Boolean = true,
                    modifier: Modifier = Modifier,
                    onOpen: () -> Unit = {}) {
    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    var showPicker by remember { mutableStateOf(false) }
    val display = value.takeIf { it.isNotBlank() }
        ?.let { runCatching { LocalDate.parse(it, fmt) }.getOrNull() }
        ?.format(DateTimeFormatter.ofPattern("yyyy년 M월 d일")) ?: ""

    FormField(if (enabled) label else "$label (반복 시 자동)", modifier = modifier, showLabel = label.isNotBlank()) {
        Row(modifier = Modifier.fillMaxWidth()
            .background(
                if (enabled) AppColors.surface else AppColors.bg,
                RoundedCornerShape(6.dp))
            .clickable(enabled = enabled) { showPicker = !showPicker; if (!showPicker.not()) onOpen() }
            .height(36.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(12.dp),
                tint = if (enabled) AppColors.textSecondary else AppColors.textHint)
            Spacer(Modifier.width(6.dp))
            Text(if (enabled) display.ifBlank { "날짜 선택" } else "반복 주기로 자동 설정",
                style = AppType.caption,
                color = if (!enabled) AppColors.textHint else if (display.isBlank()) AppColors.textHint else AppColors.textPrimary,
                modifier = Modifier.weight(1f))
            if (value.isNotBlank() && enabled) {
                IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, null, modifier = Modifier.size(10.dp), tint = AppColors.textHint)
                }
            }
        }
        if (showPicker && enabled) {
            CalendarPicker(
                selectedDate = value.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LocalDate.parse(it, fmt) }.getOrNull() },
                onSelect = { date -> onValueChange(date.format(fmt)); showPicker = false },
                onDismiss = { showPicker = false }
            )
        }
    }
}

@Composable
fun CalendarPicker(selectedDate: LocalDate?, onSelect: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    var currentMonth by remember { mutableStateOf(
        if (selectedDate != null) YearMonth.of(selectedDate.year, selectedDate.month) else YearMonth.now()
    )}
    val today = LocalDate.now()

    Card(modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.surfaceElevated),
        elevation = CardDefaults.cardElevation(4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.ChevronLeft, null, modifier = Modifier.size(16.dp))
                }
                Text(currentMonth.format(DateTimeFormatter.ofPattern("yyyy년 M월")),
                    style = AppType.body, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).wrapContentWidth(Alignment.CenterHorizontally))
                IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.ChevronRight, null, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                listOf("일","월","화","수","목","금","토").forEachIndexed { idx, d ->
                    Text(d, style = AppType.label, modifier = Modifier.weight(1f).wrapContentWidth(Alignment.CenterHorizontally),
                        color = if (idx == 0) AppColors.danger else if (idx == 6) AppColors.primary else AppColors.textSecondary)
                }
            }
            val firstDay = currentMonth.atDay(1)
            val offset = firstDay.dayOfWeek.value % 7
            val cells = mutableListOf<LocalDate?>()
            repeat(offset) { cells.add(null) }
            for (d in 1..currentMonth.lengthOfMonth()) cells.add(currentMonth.atDay(d))
            while (cells.size % 7 != 0) cells.add(null)
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEachIndexed { idx, date ->
                        Box(Modifier.weight(1f).height(26.dp).padding(1.dp)
                            .clickable(enabled = date != null) { if (date != null) onSelect(date) },
                            contentAlignment = Alignment.Center) {
                            if (date != null) {
                                val isSelected = date == selectedDate
                                val isToday = date == today
                                val dayColor = when {
                                    isSelected -> Color.White; isToday -> AppColors.primary
                                    idx == 0 -> AppColors.danger; idx == 6 -> AppColors.primary
                                    else -> AppColors.textPrimary
                                }
                                Box(Modifier.fillMaxWidth()
                                    .background(when {
                                        isSelected -> AppColors.primary
                                        isToday    -> AppColors.primaryMid
                                        else       -> Color.Transparent
                                    }, RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.Center) {
                                    Text(date.dayOfMonth.toString(), style = AppType.badge,
                                        color = if (isSelected || isToday) Color.White else dayColor,
                                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("닫기", style = AppType.caption) }
        }
    }
}

// ─────────────────────────────────────────────
// 시간 피커
// ─────────────────────────────────────────────
@Composable
fun TimePickerField(value: String, onValueChange: (String) -> Unit,
                    modifier: Modifier = Modifier,
                    onPickerOpen: () -> Unit = {}) {
    var showPicker by remember { mutableStateOf(false) }
    // value가 바깥에서 바뀌어도(예: 일정 종료시간 자동 +1시간) 선택기 초기값이 따라가도록 value를 키로 사용
    var hour   by remember(value) { mutableStateOf(value.takeIf { it.isNotBlank() }?.split(":")?.get(0)?.toIntOrNull() ?: 9) }
    var minute by remember(value) { mutableStateOf(value.takeIf { it.isNotBlank() }?.split(":")?.getOrNull(1)?.toIntOrNull() ?: 0) }

    FormField("시간", modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth()
            .background(AppColors.surface, RoundedCornerShape(6.dp))
            .clickable { if (!showPicker) { showPicker = true; onPickerOpen() } else showPicker = false }.height(36.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.Schedule, null, modifier = Modifier.size(12.dp), tint = AppColors.textSecondary)
            Spacer(Modifier.width(6.dp))
            Text(if (value.isNotBlank()) {
                    val h = hour; val ampm = if (h < 12) "오전" else "오후"
                    val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
                    "$ampm ${h12}:${String.format("%02d", minute)}"
                } else "시간 선택",
                style = AppType.caption,
                color = if (value.isBlank()) AppColors.textHint else AppColors.textPrimary,
                modifier = Modifier.weight(1f))
            if (value.isNotBlank()) {
                IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, null, modifier = Modifier.size(10.dp), tint = AppColors.textHint)
                }
            }
        }
        if (showPicker) {
            Card(modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(containerColor = AppColors.surfaceElevated),
                elevation = CardDefaults.cardElevation(4.dp)) {
                Column(Modifier.padding(10.dp)) {
                    // 오전/오후는 타이틀 줄 오른쪽에서 선택, 시(1~12)·분(10분 단위)은 아랫줄 스테퍼
                    val isPm = hour >= 12
                    val h12 = if (hour % 12 == 0) 12 else hour % 12
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("시간 선택", style = AppType.caption, fontWeight = FontWeight.Medium,
                            maxLines = 1, softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                            modifier = Modifier.weight(1f))
                        listOf(false to "오전", true to "오후").forEachIndexed { i, (pm, lbl) ->
                            val sel = pm == isPm
                            if (i > 0) Spacer(Modifier.width(4.dp))
                            Box(Modifier.clip(RoundedCornerShape(4.dp))
                                .background(if (sel) AppColors.primary else AppColors.surface)
                                .border(1.dp, if (sel) AppColors.primary else AppColors.border, RoundedCornerShape(4.dp))
                                .clickable { hour = (h12 % 12) + (if (pm) 12 else 0) }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center) {
                                Text(lbl, style = AppType.caption, maxLines = 1, softWrap = false,
                                    color = if (sel) Color.White else AppColors.textSecondary)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("시", style = AppType.label)
                            Spacer(Modifier.height(2.dp))
                            // 내부는 0~23 으로 돌려서 11 → 12 를 넘으면 오전/오후가 자동으로 바뀜 (표시는 1~12)
                            NumberScrollerSmall(value = hour, range = 0..23,
                                display = { h -> "${if (h % 12 == 0) 12 else h % 12}" },
                                onValueChange = { hour = it })
                        }
                        Text(":", style = AppType.body, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp).align(Alignment.CenterVertically))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("분", style = AppType.label)
                            Spacer(Modifier.height(2.dp))
                            NumberScrollerSmall(value = minute, range = 0..59,
                                display = { m -> String.format("%02d", m) },
                                onValueChange = { minute = it }, step = 10)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { showPicker = false },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("취소", style = AppType.caption) }
                        Spacer(Modifier.width(4.dp))
                        Button(onClick = { onValueChange(String.format("%02d:%02d", hour, minute)); showPicker = false },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            Text("확인", style = AppType.caption) }
                    }
                }
            }
        }
    }
}

@Composable
fun NumberScrollerSmall(value: Int, range: IntRange, display: (Int) -> String, onValueChange: (Int) -> Unit, step: Int = 1) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = {
            // 위 = 증가, 끝에서 순환
            onValueChange(if (value + step <= range.last) value + step else range.first)
        }, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.KeyboardArrowUp, null, modifier = Modifier.size(16.dp))
        }
        Text(display(value), style = AppType.caption, fontWeight = FontWeight.Medium,
            modifier = Modifier.width(52.dp).wrapContentWidth(Alignment.CenterHorizontally))
        IconButton(onClick = {
            // 아래 = 감소, 끝에서 순환
            onValueChange(if (value - step >= range.first) value - step else (range.last - (range.last - range.first) % step))
        }, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.KeyboardArrowDown, null, modifier = Modifier.size(16.dp))
        }
    }
}

// ─────────────────────────────────────────────
// 할일 다이얼로그  (기능 7: 반복 선택 시 마감일 disable)
// ─────────────────────────────────────────────
@Composable
fun TaskDialog(task: TaskModel?, categories: List<String>,
               attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
               maxAttachmentBytes: Long = com.done.app.model.MAX_ATTACHMENT_BYTES,
               dropbox: com.done.app.data.DesktopDropboxService? = null,
               onAttachmentChanged: (() -> Unit)? = null,
               onDismiss: () -> Unit, onSave: (TaskModel, List<String>) -> Unit) {
    var title     by remember { mutableStateOf(task?.title ?: "") }
    var note      by remember { mutableStateOf(task?.note ?: "") }
    var dueDate   by remember { mutableStateOf(
        task?.dueDate                                                       // 편집: 원본값 (없으면 "")
            ?: if (task == null) LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))  // 신규: 오늘
               else "") }
    var dueTime   by remember { mutableStateOf(task?.dueTime ?: "") }
    var startDate by remember { mutableStateOf(task?.startDate ?: "") }
    var selCat    by remember { mutableStateOf(task?.category) }
    var repeat    by remember { mutableStateOf(task?.repeat ?: RepeatType.NONE) }
    var titleErr  by remember { mutableStateOf(false) }
    var dateErr   by remember { mutableStateOf(false) }
    var showCatDropdown by remember { mutableStateOf(false) }

    val isNew = task == null
    // 신규 생성 시에도 첨부파일을 위해 ID 미리 할당
    val taskId = remember { task?.id ?: System.currentTimeMillis() }
    val repeatLocked = task != null && task.repeat != RepeatType.NONE
    val hasStartDate = startDate.isNotBlank()
    var showRepeatOffWarning by remember { mutableStateOf(false) }
    var pendingRepeatChange  by remember { mutableStateOf<RepeatType?>(null) }
    var commitAttachDeletes: (suspend () -> Unit)? by remember { mutableStateOf(null) }
    var discardAttachAdds: (suspend () -> Unit)? by remember { mutableStateOf(null) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val repeatOptions = listOf(RepeatType.NONE, RepeatType.DAILY, RepeatType.WEEKLY, RepeatType.MONTHLY)
    val hasRepeat = repeat != RepeatType.NONE

    Dialog(onDismissRequest = {
        scope.launch { discardAttachAdds?.invoke() }
        onDismiss()
    }) {
      Surface(shape = RoundedCornerShape(16.dp), color = AppColors.surface, tonalElevation = 4.dp) {
        Box(modifier = Modifier.width(480.dp).heightIn(max = 780.dp)) {
          Column(modifier = Modifier.fillMaxWidth()
              .verticalScroll(scrollState).padding(24.dp),
              verticalArrangement = Arrangement.spacedBy(16.dp)) {

            // 헤더
            Text(if (isNew) "할 일 추가" else "할 일 편집", style = AppType.title)
            Spacer(Modifier.height(0.dp))

                FormField("이름 *") {
                    AppTextField(title, { title = it; titleErr = false }, "할 일 이름을 입력하세요", titleErr)
                    if (titleErr) Text("이름을 입력해주세요", style = AppType.caption, color = AppColors.danger)
                }

                FormField("메모") {
                    OutlinedTextField(value = note, onValueChange = { note = it },
                        placeholder = { Text("메모 (선택)", style = AppType.caption, color = AppColors.textHint) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 80.dp),
                        textStyle = AppType.caption, maxLines = 3,
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.primary,
                            unfocusedBorderColor = AppColors.border))
                }

                // 반복 (시작날짜 없을 때만 활성)
                val repeatFieldLabel = when {
                    repeatLocked   -> "반복  (주기 변경 불가)"
                    hasStartDate   -> "반복  (시작날짜 지정 시 비활성)"
                    else           -> "반복"
                }
                FormField(repeatFieldLabel) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.alpha(if (repeatLocked || hasStartDate) 0.45f else 1f)) {
                        repeatOptions.forEach { rt ->
                            val sel = repeat == rt
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    if (hasStartDate) return@FilterChip
                                    when {
                                        rt == RepeatType.NONE && hasRepeat -> {
                                            pendingRepeatChange = rt
                                            showRepeatOffWarning = true
                                        }
                                        repeatLocked -> Unit
                                        else -> {
                                            repeat = rt
                                            if (rt != RepeatType.NONE) dueDate = ""
                                        }
                                    }
                                },
                                enabled = !repeatLocked && !hasStartDate || rt == RepeatType.NONE,
                                label = { Text(rt.displayName(), style = AppType.caption,
                                    color = if (sel) Color.White else AppColors.textPrimary,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AppColors.primary,
                                    selectedLabelColor = Color.White,
                                    containerColor = AppColors.surfaceElevated,
                                    labelColor = AppColors.textSecondary,
                                    disabledContainerColor = AppColors.surfaceElevated,
                                    disabledSelectedContainerColor = AppColors.primary,
                                    disabledLabelColor = AppColors.textSecondary))
                        }
                    }
                }

                // 마감일 + 알림시간 (같은 줄)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top) {
                    DatePickerField(dueDate, { dueDate = it; dateErr = false },
                        label = "마감일", enabled = !hasRepeat,
                        modifier = Modifier.weight(1f),
                        onOpen = { scope.launch { kotlinx.coroutines.delay(100); scrollState.animateScrollTo(Int.MAX_VALUE) } })
                    if (!hasRepeat) {
                        TimePickerField(dueTime, { dueTime = it },
                            modifier = Modifier.weight(1f),
                            onPickerOpen = { scope.launch { kotlinx.coroutines.delay(100); scrollState.animateScrollTo(Int.MAX_VALUE) } })
                    }
                }

                // 시작날짜 + 카테고리 (같은 줄)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top) {
                    // 시작날짜
                    DatePickerField(startDate, {
                        startDate = it
                        if (it.isNotBlank()) { repeat = RepeatType.NONE }
                        if (it.isNotBlank() && dueDate.isNotBlank() && it > dueDate) startDate = ""
                    }, label = "시작 날짜 (선택)", enabled = true, modifier = Modifier.weight(1f),
                        onOpen = { scope.launch { kotlinx.coroutines.delay(100); scrollState.animateScrollTo(Int.MAX_VALUE) } })
                    // 카테고리 드롭다운
                    if (categories.isNotEmpty()) {
                        FormField("카테고리", modifier = Modifier.weight(1f)) {
                            Box {
                                OutlinedButton(
                                    onClick = { showCatDropdown = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(6.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
                                ) {
                                    Text(selCat ?: "없음", style = AppType.caption,
                                        color = if (selCat != null) AppColors.textPrimary else AppColors.textHint,
                                        modifier = Modifier.weight(1f))
                                    Text("▼", style = AppType.caption, color = AppColors.textHint)
                                }
                                DropdownMenu(expanded = showCatDropdown,
                                    onDismissRequest = { showCatDropdown = false }) {
                                    DropdownMenuItem(
                                        text = { Text("없음", style = AppType.caption, color = AppColors.textHint) },
                                        onClick = { selCat = null; showCatDropdown = false })
                                    categories.forEach { cat ->
                                        DropdownMenuItem(
                                            text = { Text(cat, style = AppType.caption,
                                                color = if (cat == selCat) AppColors.primary else AppColors.textPrimary,
                                                fontWeight = if (cat == selCat) FontWeight.Bold else FontWeight.Normal) },
                                            onClick = { selCat = cat; showCatDropdown = false })
                                    }
                                }
                            }
                        }
                    }
                }

                // 날짜 오류 메시지
                if (dateErr) {
                    Row(modifier = Modifier.fillMaxWidth()
                        .background(AppColors.overdueBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null,
                            modifier = Modifier.size(14.dp), tint = AppColors.danger)
                        Spacer(Modifier.width(8.dp))
                        Text("시작날짜는 마감날짜보다 클 수 없어요",
                            style = AppType.caption, color = AppColors.danger)
                    }
                }
            // 첨부파일 (편집 모드에서만 - 저장된 task ID 있을 때)
            if (attachmentRepo != null) {
                HorizontalDivider(color = AppColors.border)
                AttachmentSection(
                    ownerType = "task",
                    ownerId = taskId,
                    attachmentRepo = attachmentRepo,
                    maxBytes = maxAttachmentBytes,
                    dropbox = dropbox,
                    onCommitDeletesRef = { commitAttachDeletes = it },
                    onDiscardAddsRef = { discardAttachAdds = it }
                )
            }
            // 버튼 행
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    commitAttachDeletes = null
                    scope.launch { discardAttachAdds?.invoke() }
                    onDismiss()
                }) { Text("취소") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (title.isBlank()) { titleErr = true; return@Button }
                    if (startDate.isNotBlank() && dueDate.isNotBlank() && startDate > dueDate) {
                        dateErr = true; return@Button
                    }
                    val id = taskId
                    // 완료된 항목을 수정하면 다시 미완료로 리셋 (완료일도 함께 리셋)
                    val wasDone = task?.isDone ?: false
                    onSave(TaskModel(id = id, title = title.trim(), note = note.trim(),
                        dueDate   = if (hasRepeat) null else dueDate.takeIf { it.isNotBlank() },
                        dueTime   = if (hasRepeat) null else dueTime.takeIf { it.isNotBlank() },
                        startDate = startDate.takeIf { it.isNotBlank() },
                        category  = selCat, repeat = repeat, repeatEndDate = null,
                        isDone      = if (wasDone) false else wasDone,
                        completedAt = if (wasDone) null else task?.completedAt,
                        createdAt = task?.createdAt ?: System.currentTimeMillis()), emptyList())
                    scope.launch {
                        commitAttachDeletes?.invoke()
                        onAttachmentChanged?.invoke()
                    }
                }, shape = RoundedCornerShape(6.dp)) { Text("저장") }
            }
          }
          VerticalScrollbar(
              adapter = rememberScrollbarAdapter(scrollState),
              modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp),
              style = defaultScrollbarStyle().copy(
                  unhoverColor = AppColors.scrollbarThumb.copy(alpha = 0.5f),
                  hoverColor   = AppColors.scrollbarThumb
              )
          )
        }
      }
    }

    // 반복→없음 경고 다이얼로그
    if (showRepeatOffWarning) {
        AlertDialog(
            onDismissRequest = { showRepeatOffWarning = false; pendingRepeatChange = null },
            title = { Text("반복 해제", style = AppType.title) },
            text  = { Text(
                "반복을 해제하면 같은 그룹의 모든 반복 할일이 삭제되고\n이 항목만 남습니다. 계속할까요?",
                style = AppType.body) },
            confirmButton = {
                Button(
                    onClick = {
                        repeat = pendingRepeatChange ?: RepeatType.NONE
                        dueDate = ""; dueTime = ""
                        showRepeatOffWarning = false; pendingRepeatChange = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)
                ) { Text("해제", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showRepeatOffWarning = false; pendingRepeatChange = null }) {
                    Text("취소")
                }
            }
        )
    }
}

// ─────────────────────────────────────────────
// 체크리스트 다이얼로그  (기능 5: 하위항목 필수 / 기능 7: 반복 시 마감일 disable)
// ─────────────────────────────────────────────
@Composable
fun ChecklistDialog(checklist: ChecklistModel?, categories: List<String>,
                    existingItems: List<ChecklistItemModel> = emptyList(),
                    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
                    maxAttachmentBytes: Long = com.done.app.model.MAX_ATTACHMENT_BYTES,
                    dropbox: com.done.app.data.DesktopDropboxService? = null,
                    onAttachmentChanged: (() -> Unit)? = null,
                    onDismiss: () -> Unit,
                    onSave: (ChecklistModel, List<String>, List<Long>) -> Unit) {
    var title    by remember { mutableStateOf(checklist?.title ?: "") }
    var note     by remember { mutableStateOf(checklist?.note ?: "") }
    var dueDate  by remember { mutableStateOf(
        checklist?.dueDate                                                          // 편집: 원본값 (없으면 "")
            ?: if (checklist == null) LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))  // 신규: 오늘
               else "") }
    var startDate by remember { mutableStateOf(checklist?.startDate ?: "") }
    var selCat   by remember { mutableStateOf(checklist?.category) }
    var repeat   by remember { mutableStateOf(checklist?.repeat ?: RepeatType.NONE) }
    var titleErr by remember { mutableStateOf(false) }
    var itemErr  by remember { mutableStateOf(false) }
    var dateErr  by remember { mutableStateOf(false) }
    var showCatDropdown by remember { mutableStateOf(false) }
    val hasStartDate = startDate.isNotBlank()
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var commitAttachDeletes: (suspend () -> Unit)? by remember { mutableStateOf(null) }
    var discardAttachAdds: (suspend () -> Unit)? by remember { mutableStateOf(null) }
    // - existingItemModels: 화면에 표시 중인 항목 (삭제 가능)
    // - addedTitles: 새로 추가한 항목 제목
    // - deletedIds: 삭제된 기존 항목의 id
    var existingItemModels by remember { mutableStateOf(existingItems) }
    var addedTitles  by remember { mutableStateOf(listOf<String>()) }
    var deletedIds   by remember { mutableStateOf(listOf<Long>()) }
    var newItemText  by remember { mutableStateOf("") }

    val repeatOptions = listOf(RepeatType.NONE, RepeatType.DAILY, RepeatType.WEEKLY, RepeatType.MONTHLY)
    val hasRepeat = repeat != RepeatType.NONE
    val isNew = checklist == null
    val clId = remember { checklist?.id ?: System.currentTimeMillis() }
    // 기존 반복이 있는 체크리스트: 반복 주기 변경 차단 (일반→반복은 허용)
    val repeatLocked = checklist != null && checklist.repeat != RepeatType.NONE

    // 반복→일반 전환 확인 다이얼로그 상태
    var showRepeatOffWarning by remember { mutableStateOf(false) }
    var pendingRepeatChange  by remember { mutableStateOf<RepeatType?>(null) }

    Dialog(onDismissRequest = {
        scope.launch { discardAttachAdds?.invoke() }
        onDismiss()
    }) {
      Surface(shape = RoundedCornerShape(16.dp), color = AppColors.surface, tonalElevation = 4.dp) {
        Box(modifier = Modifier.width(480.dp).heightIn(max = 780.dp)) {
          Column(modifier = Modifier.fillMaxWidth()
              .verticalScroll(scrollState).padding(24.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp)) {

            Text(if (isNew) "체크리스트 만들기" else "체크리스트 편집", style = AppType.title)
            Spacer(Modifier.height(0.dp))

                FormField("이름 *") {
                    AppTextField(title, { title = it; titleErr = false }, "체크리스트 이름", titleErr)
                    if (titleErr) Text("이름을 입력해주세요", style = AppType.caption, color = AppColors.danger)
                }

                FormField("메모 (선택)") {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        placeholder = { Text("메모 (선택)", style = AppType.caption, color = AppColors.textHint) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 80.dp),
                        textStyle = AppType.caption,
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.primary,
                            unfocusedBorderColor = AppColors.border)
                    )
                }

                FormField(if (isNew) "하위 항목 * (최소 1개)" else "하위 항목") {
                    if (itemErr)
                        Text("항목을 하나 이상 추가해야 저장할 수 있어요", style = AppType.caption, color = AppColors.danger)

                    // 기존 항목 (편집 시) — 삭제 시 deletedIds에 기록
                    existingItemModels.forEachIndexed { idx, item ->
                        Row(modifier = Modifier.fillMaxWidth()
                            .background(AppColors.surface, RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${idx + 1}.", style = AppType.caption, color = AppColors.textHint,
                                modifier = Modifier.width(20.dp))
                            Text(item.title, style = AppType.body, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                if (item.id != 0L) deletedIds = deletedIds + item.id
                                existingItemModels = existingItemModels.toMutableList().also { it.removeAt(idx) }
                                itemErr = false
                            }, modifier = Modifier.size(20.dp)) {
                                Icon(Icons.Default.Close, null, modifier = Modifier.size(11.dp), tint = AppColors.textHint)
                            }
                        }
                    }

                    // 새로 추가된 항목
                    addedTitles.forEachIndexed { idx, title ->
                        Row(modifier = Modifier.fillMaxWidth()
                            .background(AppColors.primaryLight, RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${existingItemModels.size + idx + 1}.", style = AppType.caption,
                                color = AppColors.textHint, modifier = Modifier.width(20.dp))
                            Text(title, style = AppType.body, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                addedTitles = addedTitles.toMutableList().also { it.removeAt(idx) }
                            }, modifier = Modifier.size(20.dp)) {
                                Icon(Icons.Default.Close, null, modifier = Modifier.size(11.dp), tint = AppColors.textHint)
                            }
                        }
                    }

                    // 항목 입력
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = newItemText, onValueChange = { newItemText = it; itemErr = false },
                            placeholder = { Text("항목 이름", style = AppType.caption, color = AppColors.textHint) },
                            modifier = Modifier.weight(1f),
                            singleLine = true, textStyle = AppType.body,
                            shape = RoundedCornerShape(6.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AppColors.primary,
                                unfocusedBorderColor = AppColors.border))
                        Button(onClick = {
                            if (newItemText.isNotBlank()) {
                                addedTitles = addedTitles + newItemText.trim()
                                newItemText = ""
                                itemErr = false
                            }
                        }, modifier = Modifier.height(40.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            shape = RoundedCornerShape(6.dp)) {
                            Text("추가", style = AppType.caption, color = Color.White)
                        }
                    }
                }

                // 반복 — 기존 반복 있으면 주기 변경 잠금, 시작날짜 있으면 비활성
                val repeatFieldLabel = when {
                    repeatLocked  -> "반복  (주기 변경 불가)"
                    hasStartDate  -> "반복  (시작날짜 지정 시 비활성)"
                    else          -> "반복"
                }
                FormField(repeatFieldLabel) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.alpha(if (repeatLocked || hasStartDate) 0.45f else 1f)) {
                        repeatOptions.forEach { rt ->
                            val sel = repeat == rt
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    if (hasStartDate) return@FilterChip
                                    when {
                                        rt == RepeatType.NONE && hasRepeat -> {
                                            pendingRepeatChange = rt
                                            showRepeatOffWarning = true
                                        }
                                        repeatLocked -> Unit
                                        else -> {
                                            repeat = rt
                                            if (rt != RepeatType.NONE) dueDate = ""
                                        }
                                    }
                                },
                                enabled = (!repeatLocked && !hasStartDate) || rt == RepeatType.NONE,
                                label = { Text(rt.displayName(), style = AppType.caption,
                                    color = if (sel) Color.White else AppColors.textPrimary,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AppColors.primary,
                                    selectedLabelColor = Color.White,
                                    containerColor = AppColors.surfaceElevated,
                                    labelColor = AppColors.textSecondary,
                                    disabledContainerColor = AppColors.surfaceElevated,
                                    disabledSelectedContainerColor = AppColors.primary,
                                    disabledLabelColor = AppColors.textSecondary))
                        }
                    }
                }

                // 반복→일반 전환 경고 다이얼로그
                if (showRepeatOffWarning) {
                    AlertDialog(
                        onDismissRequest = { showRepeatOffWarning = false; pendingRepeatChange = null },
                        title = { Text("반복 해제", style = AppType.title) },
                        text  = { Text(
                            "반복을 해제하면 같은 그룹의 모든 반복 항목이 삭제되고\n"
                            + "이 항목만 남습니다. 계속할까요?",
                            style = AppType.body) },
                        confirmButton = {
                            Button(
                                onClick = {
                                    repeat = pendingRepeatChange ?: RepeatType.NONE
                                    showRepeatOffWarning = false
                                    pendingRepeatChange  = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)
                            ) { Text("해제", color = Color.White) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showRepeatOffWarning = false; pendingRepeatChange = null }) {
                                Text("취소")
                            }
                        }
                    )
                }

                // 마감일 + 시작날짜 (같은 줄)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top) {
                    DatePickerField(dueDate, { dueDate = it; dateErr = false },
                        label = "마감일", enabled = !hasRepeat,
                        modifier = Modifier.weight(1f),
                        onOpen = { scope.launch { kotlinx.coroutines.delay(100); scrollState.animateScrollTo(Int.MAX_VALUE) } })
                    DatePickerField(startDate, {
                        startDate = it
                        if (it.isNotBlank()) { repeat = RepeatType.NONE }
                        if (it.isNotBlank() && dueDate.isNotBlank() && it > dueDate) startDate = ""
                    }, label = "시작 날짜 (선택)", enabled = true, modifier = Modifier.weight(1f),
                        onOpen = { scope.launch { kotlinx.coroutines.delay(100); scrollState.animateScrollTo(Int.MAX_VALUE) } })
                }

                // 카테고리 드롭다운
                if (categories.isNotEmpty()) {
                    FormField("카테고리") {
                        Box {
                            OutlinedButton(
                                onClick = { showCatDropdown = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(6.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border)
                            ) {
                                Text(selCat ?: "없음", style = AppType.caption,
                                    color = if (selCat != null) AppColors.textPrimary else AppColors.textHint,
                                    modifier = Modifier.weight(1f))
                                Text("▼", style = AppType.caption, color = AppColors.textHint)
                            }
                            DropdownMenu(expanded = showCatDropdown,
                                onDismissRequest = { showCatDropdown = false }) {
                                DropdownMenuItem(
                                    text = { Text("없음", style = AppType.caption, color = AppColors.textHint) },
                                    onClick = { selCat = null; showCatDropdown = false })
                                categories.forEach { cat ->
                                    DropdownMenuItem(
                                        text = { Text(cat, style = AppType.caption,
                                            color = if (cat == selCat) AppColors.primary else AppColors.textPrimary,
                                            fontWeight = if (cat == selCat) FontWeight.Bold else FontWeight.Normal) },
                                        onClick = { selCat = cat; showCatDropdown = false })
                                }
                            }
                        }
                    }
                }

                // 날짜 오류 메시지
                if (dateErr) {
                    Row(modifier = Modifier.fillMaxWidth()
                        .background(AppColors.overdueBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null,
                            modifier = Modifier.size(14.dp), tint = AppColors.danger)
                        Spacer(Modifier.width(8.dp))
                        Text("시작날짜는 마감날짜보다 클 수 없어요",
                            style = AppType.caption, color = AppColors.danger)
                    }
                }
            // 첨부파일
            if (attachmentRepo != null) {
                HorizontalDivider(color = AppColors.border)
                AttachmentSection(
                    ownerType = "checklist",
                    ownerId = clId,
                    attachmentRepo = attachmentRepo,
                    maxBytes = maxAttachmentBytes,
                    dropbox = dropbox,
                    onCommitDeletesRef = { commitAttachDeletes = it },
                    onDiscardAddsRef = { discardAttachAdds = it }
                )
            }
            // 버튼 행
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    commitAttachDeletes = null
                    scope.launch { discardAttachAdds?.invoke() }
                    onDismiss()
                }) { Text("취소") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (title.isBlank()) { titleErr = true; return@Button }
                    if (startDate.isNotBlank() && dueDate.isNotBlank() && startDate > dueDate) {
                        dateErr = true; return@Button
                    }
                    val totalItemCount = existingItemModels.size + addedTitles.size
                    if (isNew && totalItemCount == 0) { itemErr = true; return@Button }
                    val id = clId
                    // 완료된 항목을 수정하면 다시 미완료로 리셋 (완료일도 함께 리셋)
                    val wasDone = checklist?.isDone ?: false
                    onSave(
                        ChecklistModel(id = id, title = title.trim(), note = note.trim(),
                            dueDate   = if (hasRepeat) null else dueDate.takeIf { it.isNotBlank() },
                            startDate = startDate.takeIf { it.isNotBlank() },
                            category  = selCat, repeat = repeat,
                            repeatGroupId = checklist?.repeatGroupId,
                            isDone      = if (wasDone) false else wasDone,
                            completedAt = if (wasDone) null else checklist?.completedAt,
                            createdAt = checklist?.createdAt ?: System.currentTimeMillis()),
                        addedTitles,
                        deletedIds
                    )
                    scope.launch {
                        commitAttachDeletes?.invoke()
                        onAttachmentChanged?.invoke()
                    }
                }, shape = RoundedCornerShape(6.dp)) { Text(if (isNew) "만들기" else "저장") }
            }
          }
          VerticalScrollbar(
              adapter = rememberScrollbarAdapter(scrollState),
              modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp),
              style = defaultScrollbarStyle().copy(
                  unhoverColor = AppColors.scrollbarThumb.copy(alpha = 0.5f),
                  hoverColor   = AppColors.scrollbarThumb
              )
          )
        }
      }
    }
}
