package com.done.app.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.done.app.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskPanel(
    task: TaskModel?,
    categories: List<String>,
    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
    maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
    dropbox: com.done.app.data.DesktopDropboxService? = null,
    onAttachmentChanged: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    isExpanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    onSave: (TaskModel, List<String>, Boolean) -> Unit,
    // 캘린더 반영 중에도 패널을 열어 두기 위한 저장(패널을 닫지 않음). 저장 작업을 반환한다.
    onSaveKeepOpen: ((TaskModel, Boolean) -> kotlinx.coroutines.Job)? = null,
    // 일정 ID 가 정해지면 할일에 기록
    onEventLinked: ((Long, String?) -> Unit)? = null,
    panelWidth: Dp = 340.dp,
    onDelete: ((TaskModel, Boolean) -> Unit)? = null   // Boolean: 반복 전체 삭제 여부
) {
    var title     by remember(task?.id) { mutableStateOf(task?.title ?: "") }
    var note      by remember(task?.id) { mutableStateOf(task?.note ?: "") }
    var dueDate   by remember(task?.id) { mutableStateOf(
        task?.dueDate ?: if (task == null)
            LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) else ""
    )}
    var dueTime   by remember(task?.id) { mutableStateOf(task?.dueTime ?: "") }
    var startDate by remember(task?.id) { mutableStateOf(task?.startDate ?: "") }
    var selCat    by remember(task?.id) { mutableStateOf(task?.category) }
    var repeat    by remember(task?.id) { mutableStateOf(task?.repeat ?: RepeatType.NONE) }
    var titleErr  by remember(task?.id) { mutableStateOf(false) }
    var dateErr   by remember(task?.id) { mutableStateOf(false) }

    val isNew = task == null
    val taskId = remember(task?.id) { task?.id ?: System.currentTimeMillis() }
    val hasRepeat = repeat != RepeatType.NONE
    var showDeleteConfirm    by remember { mutableStateOf(false) }
    var showRepeatOffWarning by remember { mutableStateOf(false) }
    var pendingRepeatChange  by remember { mutableStateOf<RepeatType?>(null) }
    // 반복 해제 방식: true = 이 항목만 분리(나머지 회차 유지), false = 그룹 정리(나머지 회차 삭제)
    var releaseDetach        by remember(task?.id) { mutableStateOf(false) }
    // 주기 변경/일반→반복 저장 시 첨부 유실 경고
    var showAttachLossWarning by remember { mutableStateOf(false) }
    var attachLossCount       by remember { mutableStateOf(0) }
    var commitAttachDeletes: (suspend () -> Unit)? by remember { mutableStateOf(null) }
    var discardAttachAdds:   (suspend () -> Unit)? by remember { mutableStateOf(null) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    // ── 구글 캘린더 연동
    val gcal = remember { com.done.app.data.GoogleCalendar.service }
    val calConnected = remember { gcal.isConnected }
    var calOn    by remember(task?.id) { mutableStateOf(task?.googleEventId != null) }
    var calError by remember(task?.id) { mutableStateOf<String?>(null) }
    var calBusy  by remember(task?.id) { mutableStateOf(false) }
    // 할일은 저장됐지만 캘린더 반영이 실패해 결과 확인 후 닫기를 기다리는 상태
    var savedWithError by remember(task?.id) { mutableStateOf(false) }

    // 현재 입력값으로 모델 생성 (googleEventId 는 기존 값 유지 — 아래 saveWithCalendar 에서 갱신)
    fun buildModel(): TaskModel = TaskModel(
        id = taskId, title = title.trim(), note = note.trim(),
        dueDate   = if (hasRepeat) null else dueDate.takeIf { it.isNotBlank() },
        dueTime   = if (hasRepeat) null else dueTime.takeIf { it.isNotBlank() },
        startDate = startDate.takeIf { it.isNotBlank() },
        category  = selCat, repeat = repeat, repeatEndDate = null,
        isDone      = task?.isDone ?: false,
        completedAt = task?.completedAt,
        createdAt   = task?.createdAt ?: System.currentTimeMillis(),
        isLocked    = task?.isLocked ?: false,
        googleEventId = task?.googleEventId
    )

    // 저장: 할일을 먼저 저장한 뒤 구글 캘린더에 반영하고(최대 10초), 결과를 확인하고 닫는다.
    // 반영이 실패해도 할일은 이미 저장된 상태이며, 실패 메시지를 보여준 뒤 "닫기"로 닫는다.
    fun saveWithCalendar() {
        val base = buildModel()
        val existing = base.googleEventId
        val wantEvent = calOn && !hasRepeat
        val needCalendar = calConnected && (wantEvent || existing != null) && onSaveKeepOpen != null
        if (!needCalendar) {
            onSave(base, emptyList(), releaseDetach)
            scope.launch { commitAttachDeletes?.invoke(); onAttachmentChanged?.invoke() }
            return
        }
        // 스위치를 껐거나 반복으로 바꾼 경우: 일정 ID 를 비워 저장하고 일정은 삭제
        val toSave = if (!wantEvent) base.copy(googleEventId = null) else base
        calBusy = true; calError = null
        scope.launch {
            onSaveKeepOpen!!(toSave, releaseDetach).join()
            commitAttachDeletes?.invoke(); onAttachmentChanged?.invoke()
            // 패널이 닫혀도 끝까지 실행되도록 앱 범위에서 수행
            val work = com.done.app.data.GoogleCalendar.appScope.async {
                if (wantEvent) {
                    gcal.upsertEvent(toSave).also { r ->
                        r.getOrNull()?.let { id -> if (id != existing) onEventLinked?.invoke(toSave.id, id) }
                    }.map { Unit }
                } else gcal.deleteEvent(existing!!)
            }
            val result = kotlinx.coroutines.withTimeoutOrNull(10_000L) { work.await() }
            calBusy = false
            when {
                result == null -> {
                    // 시간 초과: 할일은 저장됨, 반영은 백그라운드에서 계속
                    onDismiss()
                }
                result.isFailure -> {
                    calError = "할일은 저장됐어요. 캘린더 반영 실패: " + (result.exceptionOrNull()?.message ?: "알 수 없는 오류")
                    savedWithError = true
                }
                else -> onDismiss()
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxHeight().width(panelWidth).background(AppColors.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── 헤더
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isNew) "할 일 추가" else "할 일 편집",
                    style = AppType.title, modifier = Modifier.weight(1f)
                )
                if (!isNew && onDelete != null) {
                    val isObjLocked = task?.isLocked == true
                    IconButton(onClick = { if (!isObjLocked) showDeleteConfirm = true },
                        enabled = !isObjLocked, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, "삭제",
                            modifier = Modifier.size(16.dp),
                            tint = if (task?.isLocked == true) AppColors.danger.copy(alpha = 0.3f) else AppColors.danger)
                    }
                }
                IconButton(onClick = onToggleExpand, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (isExpanded) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowLeft,
                        "크기 조절", modifier = Modifier.size(16.dp), tint = AppColors.textHint
                    )
                }
                IconButton(onClick = {
                    scope.launch { discardAttachAdds?.invoke() }
                    onDismiss()
                }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, "닫기",
                        modifier = Modifier.size(16.dp), tint = AppColors.textHint)
                }
            }

            HorizontalDivider(color = AppColors.border)

            // ── 이름
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("이름 *", style = AppType.label)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; titleErr = false },
                    placeholder = { Text("할 일 이름", style = AppType.caption, color = AppColors.textHint) },
                    isError = titleErr,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = AppType.body,
                    shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary,
                        unfocusedBorderColor = AppColors.border,
                        errorBorderColor = AppColors.danger
                    )
                )
                if (titleErr) Text("이름을 입력해주세요", style = AppType.caption, color = AppColors.danger)
            }

            // ── 메모
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("메모", style = AppType.label)
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    placeholder = { Text("메모 (선택)", style = AppType.caption, color = AppColors.textHint) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 80.dp),
                    textStyle = AppType.caption, maxLines = 3,
                    shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary,
                        unfocusedBorderColor = AppColors.border
                    )
                )
            }



            // ── 마감일 + 알림시간 (같은 행)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // 마감일
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DatePickerField(
                        value = dueDate,
                        onValueChange = { dueDate = it; dateErr = false },
                        label = if (hasRepeat) "" else "마감일",
                        enabled = !hasRepeat,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dateErr) Text("시작이 마감보다 늦음", style = AppType.caption, color = AppColors.danger)
                }
                // 알림시간
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TimePickerField(
                        value = dueTime,
                        onValueChange = { dueTime = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ── 시작날짜 + 카테고리 (같은 행)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // 시작날짜
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DatePickerField(
                        value = startDate,
                        onValueChange = { startDate = it },
                        label = "시작날짜",
                        enabled = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                // 카테고리
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("카테고리", style = AppType.label)
                    var catExpanded by remember { mutableStateOf(false) }
                    Box {
                        Row(modifier = Modifier
                            .fillMaxWidth().height(36.dp)
                            .background(AppColors.surface, RoundedCornerShape(6.dp))
                            .clickable { catExpanded = true }
                            .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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

            // ── 반복
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("반복", style = AppType.label)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RepeatType.NONE, RepeatType.DAILY, RepeatType.WEEKLY, RepeatType.MONTHLY)
                        .forEach { rt ->
                            val sel = repeat == rt
                            Box(modifier = Modifier
                                .background(
                                    if (sel) AppColors.primary else AppColors.surfaceElevated,
                                    RoundedCornerShape(6.dp))
                                .clickable {
                                    if (rt == RepeatType.NONE && repeat != RepeatType.NONE && !isNew) {
                                        pendingRepeatChange = rt; showRepeatOffWarning = true
                                    } else { repeat = rt; if (rt != RepeatType.NONE) releaseDetach = false }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(rt.displayName(), style = AppType.caption,
                                    color = if (sel) Color.White else AppColors.textSecondary)
                            }
                        }
                }
            }

            // ── 구글 캘린더 (설정에서 연결된 경우에만, 반복 할일 제외)
            if (calConnected && !hasRepeat) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("구글 캘린더에 등록", style = AppType.label)
                        Text(if (task?.googleEventId != null) "등록됨 · 저장하면 일정도 함께 수정돼요"
                             else "마감일(또는 시작날짜)이 일정 날짜가 돼요",
                            style = AppType.caption, color = AppColors.textHint)
                    }
                    Switch(checked = calOn, onCheckedChange = { calOn = it; calError = null })
                }
                calError?.let { Text(it, style = AppType.caption, color = AppColors.danger) }
            } else if (calConnected && hasRepeat && task?.googleEventId != null) {
                Text("반복으로 바꾸면 기존 구글 캘린더 일정은 삭제돼요",
                    style = AppType.caption, color = AppColors.textHint)
                calError?.let { Text(it, style = AppType.caption, color = AppColors.danger) }
            }

            // ── 첨부파일
            if (attachmentRepo != null) {
                HorizontalDivider(color = AppColors.border)
                AttachmentSection(
                    ownerType = "task", ownerId = taskId,
                    attachmentRepo = attachmentRepo,
                    maxBytes = maxAttachmentBytes, dropbox = dropbox,
                    onAttachmentChanged = onAttachmentChanged,
                    onCommitDeletesRef = { commitAttachDeletes = it },
                    onDiscardAddsRef   = { discardAttachAdds = it }
                )
            }

            HorizontalDivider(color = AppColors.border)

            // ── 저장/취소
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth()) {
                if (!savedWithError) TextButton(
                    enabled = !calBusy,
                    onClick = {
                        scope.launch { discardAttachAdds?.invoke() }
                        onDismiss()
                    }) { Text("취소", color = AppColors.textHint) }
                Button(
                    enabled = !calBusy,
                    onClick = {
                        if (savedWithError) { onDismiss(); return@Button }
                        if (title.isBlank()) { titleErr = true; return@Button }
                        if (startDate.isNotBlank() && dueDate.isNotBlank() && startDate > dueDate) {
                            dateErr = true; return@Button
                        }
                        val performSave: () -> Unit = { saveWithCalendar() }
                        // 주기 변경/일반→반복은 그룹 재생성 → 기존 첨부 유실 경고
                        val caseRegen = task != null && task.repeat != repeat && repeat != RepeatType.NONE
                        if (caseRegen && attachmentRepo != null) {
                            scope.launch {
                                val cnt = runCatching { attachmentRepo.getByOwner("task", taskId).size }.getOrDefault(0)
                                if (cnt > 0) { attachLossCount = cnt; showAttachLossWarning = true }
                                else performSave()
                            }
                        } else performSave()
                    },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)
                ) { Text(if (calBusy) "반영 중…" else if (savedWithError) "닫기" else if (isNew) "추가" else "저장", color = Color.White) }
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

    if (showDeleteConfirm) {
        val isRepeatItem = task?.repeatGroupId != null
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(if (isRepeatItem) "반복 할일 삭제" else "삭제 확인", style = AppType.title) },
            text  = { Text(
                if (isRepeatItem) "\"$title\"은(는) 반복 할일입니다.\n삭제 범위를 선택하세요.\n휴지통으로 이동하며 30일 안에 복구할 수 있어요."
                else "\"$title\"을(를) 삭제할까요?\n휴지통으로 이동하며 30일 안에 복구할 수 있어요.",
                style = AppType.body) },
            confirmButton = {
                if (isRepeatItem) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(task!!, false) },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                            Text("이 회차만 삭제", color = Color.White)
                        }
                        Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(task!!, true) },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                            Text("반복 전체 삭제", color = Color.White)
                        }
                    }
                } else {
                    Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(task!!, false) },
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                        Text("삭제", color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("취소") }
            }
        )
    }

    if (showRepeatOffWarning) {
        AlertDialog(
            onDismissRequest = { showRepeatOffWarning = false; pendingRepeatChange = null },
            title = { Text("반복 해제", style = AppType.title) },
            text  = { Text("반복을 해제하는 방식을 선택하세요.\n\n" +
                "· 이 항목만 분리: 이 항목만 일반 할일로 바뀌고,\n  나머지 반복 할일들은 그대로 유지됩니다.\n" +
                "· 그룹 정리: 같은 그룹의 다른 반복 할일을 모두 삭제하고\n  이 항목만 남깁니다. (삭제된 회차는 휴지통에서 복구할 수 있어요)", style = AppType.body) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        releaseDetach = true
                        repeat = pendingRepeatChange ?: RepeatType.NONE
                        dueDate = task?.dueDate ?: ""; dueTime = task?.dueTime ?: ""
                        showRepeatOffWarning = false; pendingRepeatChange = null
                    }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                        Text("이 항목만 분리", color = Color.White)
                    }
                    Button(onClick = {
                        releaseDetach = false
                        repeat = pendingRepeatChange ?: RepeatType.NONE
                        dueDate = task?.dueDate ?: ""; dueTime = task?.dueTime ?: ""
                        showRepeatOffWarning = false; pendingRepeatChange = null
                    }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                        Text("그룹 정리", color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showRepeatOffWarning = false; pendingRepeatChange = null }) { Text("취소") }
            }
        )
    }

    if (showAttachLossWarning) {
        AlertDialog(
            onDismissRequest = { showAttachLossWarning = false },
            title = { Text("첨부파일 안내", style = AppType.title) },
            text  = { Text("반복을 변경하면 항목이 새로 생성되어\n기존 첨부파일 ${attachLossCount}개는 유지되지 않습니다. 계속할까요?", style = AppType.body) },
            confirmButton = {
                Button(onClick = {
                    showAttachLossWarning = false
                    saveWithCalendar()
                }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                    Text("계속", color = Color.White)
                }
            },
            dismissButton = { TextButton(onClick = { showAttachLossWarning = false }) { Text("취소") } }
        )
    }
}
