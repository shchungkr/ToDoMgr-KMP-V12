package com.done.app.ui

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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import com.done.app.model.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChecklistPanel(
    checklist: ChecklistModel?,
    categories: List<String>,
    existingItems: List<ChecklistItemModel> = emptyList(),
    allChecklists: List<ChecklistModel> = emptyList(),   // 같은 주 주간운동 중복 검사용
    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
    maxAttachmentBytes: Long = MAX_ATTACHMENT_BYTES,
    dropbox: com.done.app.data.DesktopDropboxService? = null,
    onAttachmentChanged: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    isExpanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    onSave: (ChecklistModel, List<String>, List<Long>, Boolean) -> Unit,
    onRenameItems: (List<ChecklistItemModel>) -> Unit = {},   // 이름이 바뀐 기존 하위항목
    panelWidth: Dp = 340.dp,
    onDelete: ((ChecklistModel, Boolean) -> Unit)? = null   // Boolean: 반복 전체 삭제 여부
) {
    var title    by remember(checklist?.id) { mutableStateOf(checklist?.title ?: "") }
    var note     by remember(checklist?.id) { mutableStateOf(checklist?.note ?: "") }
    var dueDate  by remember(checklist?.id) { mutableStateOf(
        checklist?.dueDate ?: if (checklist == null)
            java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")) else ""
    )}
    var startDate by remember(checklist?.id) { mutableStateOf(checklist?.startDate ?: "") }
    var dueTime   by remember(checklist?.id) { mutableStateOf(checklist?.dueTime ?: "") }   // 마감 시간 (할일과 동일)
    var showCal   by remember(checklist?.id) { mutableStateOf(checklist?.showInCalendar ?: false) }   // 구글 캘린더에 표시
    var selCat   by remember(checklist?.id) { mutableStateOf(checklist?.category) }
    var repeat   by remember(checklist?.id) { mutableStateOf(checklist?.repeat ?: RepeatType.NONE) }
    var titleErr by remember(checklist?.id) { mutableStateOf(false) }
    var itemErr  by remember(checklist?.id) { mutableStateOf(false) }
    var dateErr  by remember(checklist?.id) { mutableStateOf(false) }
    var dupErr   by remember(checklist?.id) { mutableStateOf(false) }
    var nextWeek by remember(checklist?.id) { mutableStateOf(checklist?.repeatNextWeek ?: true) }

    val isNew = checklist == null
    val clId = remember(checklist?.id) { checklist?.id ?: System.currentTimeMillis() }
    val hasRepeat = repeat != RepeatType.NONE
    val repeatLocked = checklist != null && checklist.repeat != RepeatType.NONE

    var existingItemModels by remember(checklist?.id) { mutableStateOf(existingItems) }
    var addedTitles  by remember(checklist?.id) { mutableStateOf(listOf<String>()) }
    var deletedIds   by remember(checklist?.id) { mutableStateOf(listOf<Long>()) }
    var newItemText  by remember(checklist?.id) { mutableStateOf("") }

    fun commitRenames() {
        val orig = existingItems.associateBy { it.id }
        val changed = existingItemModels.filter { m ->
            val o = orig[m.id]; o != null && m.title.isNotBlank() && o.title != m.title.trim()
        }.map { it.copy(title = it.title.trim()) }
        if (changed.isNotEmpty()) onRenameItems(changed)
    }

    // 생성 템플릿 (신규 생성 시에만)
    var template by remember(checklist?.id) { mutableStateOf("자유입력") }
    var templateMenuOpen by remember { mutableStateOf(false) }
    var showDeleteConfirm    by remember { mutableStateOf(false) }
    var showRepeatOffWarning by remember { mutableStateOf(false) }
    var pendingRepeatChange  by remember { mutableStateOf<RepeatType?>(null) }
    // 반복 해제 방식: true = 이 항목만 분리(나머지 회차 유지), false = 그룹 정리(나머지 회차 삭제)
    var releaseDetach        by remember(checklist?.id) { mutableStateOf(false) }
    // 일반→반복 저장 시 첨부 유실 경고
    var showAttachLossWarning by remember { mutableStateOf(false) }
    var attachLossCount       by remember { mutableStateOf(0) }
    var commitAttachDeletes: (suspend () -> Unit)? by remember { mutableStateOf(null) }
    var discardAttachAdds:   (suspend () -> Unit)? by remember { mutableStateOf(null) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    // 저장: 하단 저장 버튼과 상단 저장 아이콘에서 공용
    fun doSave() {
        if (title.isBlank()) { titleErr = true; return }
        if (startDate.isNotBlank() && dueDate.isNotBlank() && startDate > dueDate) { dateErr = true; return }
        if (isNew && existingItemModels.size + addedTitles.size == 0) { itemErr = true; return }
        // 같은 주(월~일)에 주간운동 체크리스트가 이미 있으면 만들지 않음
        if (com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(title.trim()) && allChecklists.any { o ->
                o.id != clId && com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(o.title) &&
                com.done.app.util.WeeklyExerciseCalc.isSameWeek(o.startDate, o.dueDate, startDate, dueDate) }) {
            dupErr = true; return
        }
        val performSave: () -> Unit = {
            val wasDone = checklist?.isDone ?: false
            commitRenames(); onSave(ChecklistModel(id = clId, title = com.done.app.util.WeeklyExerciseCalc.autoTitle(title.trim(), startDate, dueDate), note = note.trim(),
                dueDate = if (hasRepeat) null else dueDate.takeIf { it.isNotBlank() },
                dueTime = if (hasRepeat) null else dueTime.takeIf { it.isNotBlank() },
                startDate = startDate.takeIf { it.isNotBlank() },
                category = selCat, repeat = repeat, repeatGroupId = checklist?.repeatGroupId,
                isDone = wasDone,
                completedAt = checklist?.completedAt,
                createdAt = checklist?.createdAt ?: System.currentTimeMillis(),
                isLocked = checklist?.isLocked ?: false,
                repeatNextWeek = nextWeek && com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(title.trim()) && !hasRepeat,
                showInCalendar = showCal),
                addedTitles.map { it.trim() }.filter { it.isNotEmpty() }, deletedIds, releaseDetach)
            scope.launch { commitAttachDeletes?.invoke(); onAttachmentChanged?.invoke() }
        }
        // 일반→반복(재생성)은 기존 첨부가 유지되지 않음 → 사전 경고
        val caseRegen = checklist != null && checklist.repeat != repeat && repeat != RepeatType.NONE
        if (caseRegen && attachmentRepo != null) {
            scope.launch {
                val cnt = runCatching { attachmentRepo.getByOwner("checklist", clId).size }.getOrDefault(0)
                if (cnt > 0) { attachLossCount = cnt; showAttachLossWarning = true }
                else performSave()
            }
        } else performSave()
    }

    Box(modifier = Modifier.fillMaxHeight().width(panelWidth).background(AppColors.surface)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 헤더
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNew) "체크리스트 만들기" else "체크리스트 편집",
                    style = AppType.title)
                if (isNew) {
                    Spacer(Modifier.width(8.dp))
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AppColors.surfaceElevated)
                                .clickable { templateMenuOpen = true }
                                .padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(template, style = AppType.caption,
                                color = if (template == "자유입력") AppColors.textHint else AppColors.primary)
                            Icon(Icons.Default.KeyboardArrowDown, "템플릿",
                                modifier = Modifier.size(14.dp), tint = AppColors.textHint)
                        }
                        DropdownMenu(expanded = templateMenuOpen,
                            onDismissRequest = { templateMenuOpen = false }) {
                            listOf("자유입력", "주간운동", "쇼핑목록").forEach { t ->
                                DropdownMenuItem(text = { Text(t, style = AppType.body) }, onClick = {
                                    templateMenuOpen = false
                                    if (t == template) return@DropdownMenuItem
                                    template = t
                                    if (t == "주간운동") {
                                        // 가장 가까운 월요일 ~ 그 주 일요일
                                        val mon = java.time.LocalDate.now().with(
                                            java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY))
                                        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                                        title = com.done.app.util.WeeklyExerciseCalc.exerciseTitle(mon); titleErr = false
                                        addedTitles = listOf("1", "2", "3"); itemErr = false
                                        startDate = mon.format(fmt)
                                        dueDate   = mon.plusDays(6).format(fmt); dateErr = false
                                        selCat = "Health"
                                        repeat = RepeatType.NONE   // 시작날짜가 있으면 반복 불가 규칙 유지
                                    } else if (t == "쇼핑목록") {
                                        // 이름: 쇼핑목록(카테고리), 마감일: 일주일 후, 하위항목 TBD 1개 기본 생성
                                        val fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                                        title = com.done.app.util.ShoppingMemo.titleFor(selCat); titleErr = false
                                        addedTitles = listOf("TBD"); itemErr = false
                                        startDate = ""
                                        dueDate = java.time.LocalDate.now().plusDays(7).format(fmt); dateErr = false
                                    } else {
                                        // 자유입력: 신규 초기 상태로 복원
                                        title = ""; addedTitles = listOf()
                                        startDate = ""
                                        dueDate = java.time.LocalDate.now().format(
                                            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                                        selCat = null
                                    }
                                })
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!isNew && onDelete != null) {
                    val isObjLocked = checklist.isLocked
                    IconButton(onClick = { if (!isObjLocked) showDeleteConfirm = true },
                        enabled = !isObjLocked, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, "삭제", modifier = Modifier.size(16.dp),
                            tint = if (isObjLocked) AppColors.danger.copy(alpha = 0.3f) else AppColors.danger)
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
                IconButton(onClick = {
                    scope.launch { discardAttachAdds?.invoke() }
                    onDismiss()
                }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, "닫기", modifier = Modifier.size(16.dp), tint = AppColors.textHint)
                }
            }
            HorizontalDivider(color = AppColors.border)

            // 이름
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("이름 *", style = AppType.label)
                val sug = rememberTitleSuggest()
                val pick: (TitleSuggestDesktop.Item) -> Unit = { s ->
                    title = s.title; titleErr = false; dupErr = false
                    if (selCat == null && !s.category.isNullOrBlank()) selCat = s.category   // 카테고리가 비었으면 채움
                }
                OutlinedTextField(value = title, onValueChange = { title = it; titleErr = false; dupErr = false; sug.typed() },
                    placeholder = { Text("체크리스트 이름", style = AppType.caption, color = AppColors.textHint) },
                    isError = titleErr, modifier = Modifier.fillMaxWidth().titleSuggestKeys(sug, title, pick), singleLine = true,
                    textStyle = AppType.body, shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
                TitleSuggestList(sug, title, pick)
                if (titleErr) Text("이름을 입력해주세요", style = AppType.caption, color = AppColors.danger)
            }

            // 메모
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("메모", style = AppType.label)
                OutlinedTextField(value = note, onValueChange = { note = it },
                    placeholder = { Text("메모 (선택)", style = AppType.caption, color = AppColors.textHint) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 80.dp),
                    textStyle = AppType.caption, maxLines = 3, shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
            }

            // 하위 항목
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (isNew) "하위 항목 * (최소 1개)" else "하위 항목", style = AppType.label)
                if (itemErr) Text("항목을 하나 이상 추가해야 해요", style = AppType.caption, color = AppColors.danger)
                existingItemModels.forEachIndexed { idx, item ->
                    Row(modifier = Modifier.fillMaxWidth()
                        .background(AppColors.surfaceElevated, RoundedCornerShape(4.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${idx + 1}.", style = AppType.caption, color = AppColors.textHint,
                            modifier = Modifier.width(20.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = item.title,
                            onValueChange = { v ->
                                existingItemModels = existingItemModels.toMutableList().also { it[idx] = item.copy(title = v) }
                            },
                            singleLine = true,
                            textStyle = AppType.body.copy(color = AppColors.textPrimary),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.primary),
                            modifier = Modifier.weight(1f))
                        // 완료 여부 표시 (읽기 전용)
                        Text(if (item.isDone) "✓ 완료" else "○", style = AppType.caption,
                            color = if (item.isDone) AppColors.primary else AppColors.textHint,
                            modifier = Modifier.padding(horizontal = 6.dp))
                        IconButton(onClick = {
                            if (item.id != 0L) deletedIds = deletedIds + item.id
                            existingItemModels = existingItemModels.toMutableList().also { it.removeAt(idx) }
                            itemErr = false
                        }, modifier = Modifier.size(20.dp)) {
                            Icon(Icons.Default.Close, null, modifier = Modifier.size(11.dp), tint = AppColors.textHint)
                        }
                    }
                }
                addedTitles.forEachIndexed { idx, t ->
                    Row(modifier = Modifier.fillMaxWidth()
                        .background(AppColors.primaryLight, RoundedCornerShape(4.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${existingItemModels.size + idx + 1}.", style = AppType.caption,
                            color = AppColors.textHint, modifier = Modifier.width(20.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = t,
                            onValueChange = { v -> addedTitles = addedTitles.toMutableList().also { it[idx] = v } },
                            singleLine = true,
                            textStyle = AppType.body.copy(color = AppColors.textPrimary),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.primary),
                            modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            addedTitles = addedTitles.toMutableList().also { it.removeAt(idx) }
                        }, modifier = Modifier.size(20.dp)) {
                            Icon(Icons.Default.Close, null, modifier = Modifier.size(11.dp), tint = AppColors.textHint)
                        }
                    }
                }
                // 하위 항목 자동완성: 예전에 쓴 항목 이름 (이 체크리스트에 이미 있는 건 빼고)
                val itemSug = rememberItemSuggest()
                itemSug.exclude = (existingItemModels.filter { it.id !in deletedIds }.map { it.title.trim() } + addedTitles.map { it.trim() }).toSet()
                val pickItem: (TitleSuggestDesktop.Item) -> Unit = { s -> newItemText = s.title; itemErr = false }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newItemText, onValueChange = { newItemText = it; itemErr = false; itemSug.typed() },
                        placeholder = { Text("항목 이름", style = AppType.caption, color = AppColors.textHint) },
                        modifier = Modifier.weight(1f).titleSuggestKeys(itemSug, newItemText, pickItem), singleLine = true, textStyle = AppType.body,
                        shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
                    Button(onClick = {
                        if (newItemText.isNotBlank()) { addedTitles = addedTitles + newItemText.trim(); newItemText = ""; itemErr = false }
                    }, modifier = Modifier.height(40.dp), contentPadding = PaddingValues(horizontal = 12.dp),
                        shape = RoundedCornerShape(6.dp)) { Text("추가", style = AppType.caption, color = Color.White) }
                }
                TitleSuggestList(itemSug, newItemText, pickItem)
            }

            // 마감일 + 시간 (같은 행, 할일과 동일)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    DatePickerField(dueDate, { dueDate = it; dateErr = false; dupErr = false
                        title = com.done.app.util.WeeklyExerciseCalc.autoTitle(title.trim(), startDate, it) },
                        label = if (hasRepeat) "" else "마감일", enabled = !hasRepeat, modifier = Modifier.fillMaxWidth())
                }
                Column(modifier = Modifier.weight(1f)) {
                    TimePickerField(value = dueTime, onValueChange = { dueTime = it }, modifier = Modifier.fillMaxWidth(),
                        info = timeInfo(title, startDate, dueDate), dialogTitle = "마감시간 선택")
                }
            }
            if (dateErr) Text("시작날짜가 마감일보다 늦습니다", style = AppType.caption, color = AppColors.danger)
            // ── 구글 캘린더에 표시 (기본 꺼짐)
            GcalShowRow(showCal) { showCal = it }
            if (dupErr) Text("같은 주에 주간운동 체크리스트가 이미 있습니다", style = AppType.caption, color = AppColors.danger)

            // 시작날짜 + 카테고리 (같은 행, 할일과 동일)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    DatePickerField(startDate, {
                        startDate = it; dupErr = false
                        title = com.done.app.util.WeeklyExerciseCalc.autoTitle(title.trim(), it, dueDate)   // 주간운동 이름 주차 실시간 반영
                        if (it.isNotBlank()) repeat = RepeatType.NONE
                    }, label = "시작날짜", enabled = true, modifier = Modifier.fillMaxWidth())
                }
                // 카테고리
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
                                onClick = {
                                    selCat = null; catExpanded = false
                                    if (isNew && template == "쇼핑목록") title = com.done.app.util.ShoppingMemo.titleFor(null)
                                })
                            categories.forEach { cat ->
                                DropdownMenuItem(text = { Text(cat, style = AppType.body) },
                                    onClick = {
                                        selCat = cat; catExpanded = false
                                        if (isNew && template == "쇼핑목록") title = com.done.app.util.ShoppingMemo.titleFor(cat)
                                    })
                            }
                        }
                    }
                }
            }

            // 반복
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("반복", style = AppType.label)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RepeatType.NONE, RepeatType.DAILY, RepeatType.WEEKLY, RepeatType.MONTHLY).forEach { rt ->
                        val sel = repeat == rt
                        // 시작날짜가 있으면 전체 잠금, 기존 반복 체크리스트는 '없음'(해제)만 허용
                        val chipLocked = startDate.isNotBlank() || (repeatLocked && rt != RepeatType.NONE)
                        Box(modifier = Modifier
                            .alpha(if (chipLocked) 0.45f else 1f)
                            .background(if (sel) AppColors.primary else AppColors.surfaceElevated, RoundedCornerShape(6.dp))
                            .clickable {
                                if (chipLocked) return@clickable
                                if (rt == RepeatType.NONE && hasRepeat && !isNew) {
                                    pendingRepeatChange = rt; showRepeatOffWarning = true
                                } else { repeat = rt; if (rt != RepeatType.NONE) dueDate = "" }
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(rt.displayName(), style = AppType.caption,
                                color = if (sel) Color.White else AppColors.textSecondary)
                        }
                    }
                }
            }

            // 주간운동: 차주반복 (완료하면 바로 다음 주 월~일 체크리스트 자동 생성)
            if (com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(title.trim()) && !hasRepeat) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("차주반복", style = AppType.body)
                        Text("완료하면 다음 주 월~일 체크리스트를 자동 생성", style = AppType.caption, color = AppColors.textSecondary)
                    }
                    Switch(checked = nextWeek, onCheckedChange = { nextWeek = it })
                }
            }

            // 첨부파일
            if (attachmentRepo != null) {
                HorizontalDivider(color = AppColors.border)
                AttachmentSection(ownerType = "checklist", ownerId = clId,
                    attachmentRepo = attachmentRepo, maxBytes = maxAttachmentBytes, dropbox = dropbox,
                    onAttachmentChanged = onAttachmentChanged,
                    onCommitDeletesRef = { commitAttachDeletes = it },
                    onDiscardAddsRef   = { discardAttachAdds = it })
            }

            HorizontalDivider(color = AppColors.border)

            // 저장/취소
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    scope.launch { discardAttachAdds?.invoke() }
                    onDismiss()
                }) { Text("취소", color = AppColors.textHint) }
                Button(onClick = { doSave() }, shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                    Text(if (isNew) "만들기" else "저장", color = Color.White)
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
        val isRepeatItem = checklist?.repeatGroupId != null
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(if (isRepeatItem) "반복 체크리스트 삭제" else "삭제 확인", style = AppType.title) },
            text  = { Text(
                if (isRepeatItem) "\"$title\"은(는) 반복 체크리스트입니다.\n삭제 범위를 선택하세요.\n휴지통으로 이동하며 30일 안에 복구할 수 있어요."
                else "\"$title\"을(를) 삭제할까요?\n휴지통으로 이동하며 30일 안에 복구할 수 있어요.",
                style = AppType.body) },
            confirmButton = {
                if (isRepeatItem) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(checklist!!, false) },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                            Text("이 회차만 삭제", color = Color.White)
                        }
                        Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(checklist!!, true) },
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                            Text("반복 전체 삭제", color = Color.White)
                        }
                    }
                } else {
                    Button(onClick = { showDeleteConfirm = false; onDelete?.invoke(checklist!!, false) },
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
                "· 이 항목만 분리: 이 항목만 일반 체크리스트로 바뀌고,\n  나머지 반복 회차들은 그대로 유지됩니다.\n" +
                "· 그룹 정리: 같은 그룹의 다른 반복 회차를 모두 삭제하고\n  이 항목만 남깁니다. (삭제된 회차는 휴지통에서 복구할 수 있어요)", style = AppType.body) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        releaseDetach = true
                        repeat = pendingRepeatChange ?: RepeatType.NONE
                        showRepeatOffWarning = false; pendingRepeatChange = null
                    }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                        Text("이 항목만 분리", color = Color.White)
                    }
                    Button(onClick = {
                        releaseDetach = false
                        repeat = pendingRepeatChange ?: RepeatType.NONE
                        showRepeatOffWarning = false; pendingRepeatChange = null
                    }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                        Text("그룹 정리", color = Color.White)
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showRepeatOffWarning = false; pendingRepeatChange = null }) { Text("취소") } }
        )
    }

    if (showAttachLossWarning) {
        AlertDialog(
            onDismissRequest = { showAttachLossWarning = false },
            title = { Text("첨부파일 안내", style = AppType.title) },
            text  = { Text("반복을 설정하면 항목이 새로 생성되어\n기존 첨부파일 ${attachLossCount}개는 유지되지 않습니다. 계속할까요?", style = AppType.body) },
            confirmButton = {
                Button(onClick = {
                    showAttachLossWarning = false
                    val wasDone = checklist?.isDone ?: false
                    commitRenames(); onSave(ChecklistModel(id = clId, title = com.done.app.util.WeeklyExerciseCalc.autoTitle(title.trim(), startDate, dueDate), note = note.trim(),
                        dueDate = if (hasRepeat) null else dueDate.takeIf { it.isNotBlank() },
                        dueTime = if (hasRepeat) null else dueTime.takeIf { it.isNotBlank() },
                        startDate = startDate.takeIf { it.isNotBlank() },
                        category = selCat, repeat = repeat, repeatGroupId = checklist?.repeatGroupId,
                        isDone = wasDone,
                        completedAt = checklist?.completedAt,
                        createdAt = checklist?.createdAt ?: System.currentTimeMillis(),
                        isLocked = checklist?.isLocked ?: false,
                        repeatNextWeek = nextWeek && com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(title.trim()) && !hasRepeat,
                        showInCalendar = showCal),
                        addedTitles.map { it.trim() }.filter { it.isNotEmpty() }, deletedIds, releaseDetach)
                    scope.launch { commitAttachDeletes?.invoke(); onAttachmentChanged?.invoke() }
                }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) {
                    Text("계속", color = Color.White)
                }
            },
            dismissButton = { TextButton(onClick = { showAttachLossWarning = false }) { Text("취소") } }
        )
    }
}
