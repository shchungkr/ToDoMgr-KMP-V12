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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import com.done.app.model.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun MemoPanel(
    memo: MemoModel?,
    categories: List<String>,
    pendingId: Long = System.currentTimeMillis(),
    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
    dropbox: com.done.app.data.DesktopDropboxService? = null,
    onAttachmentChanged: (() -> Unit)? = null,
    onSave: (body: String, category: String?) -> Unit,
    onDelete: () -> Unit,
    panelWidth: Dp = 340.dp,
    isExpanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var body     by remember(memo?.id) { mutableStateOf(memo?.body ?: "") }
    var selCat   by remember(memo?.id) { mutableStateOf(memo?.category) }
    var editMode by remember(memo?.id) { mutableStateOf(memo == null) }
    val isNew = memo == null
    val ownerId = memo?.id ?: pendingId
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val dtFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var commitDeletes by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    var discardAdds   by remember { mutableStateOf<(suspend () -> Unit)?>(null) }

    // 저장: 하단 저장 버튼과 상단 저장 아이콘에서 공용
    fun doSave() {
        if (body.isNotBlank()) {
            scope.launch {
                commitDeletes?.invoke()
                onSave(body.trim(), selCat)
                onAttachmentChanged?.invoke()
            }
        }
    }

    Box(modifier = Modifier.fillMaxHeight().width(panelWidth).background(AppColors.surface)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 헤더
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNew) "메모 추가" else "메모",
                    style = AppType.title, modifier = Modifier.weight(1f))
                // 전체복사
                val clipboard = LocalClipboardManager.current
                if (!isNew) {
                    val isLocked = memo?.isLocked == true
                    IconButton(onClick = {
                        val text = if (editMode) body else memo?.body ?: ""
                        clipboard.setText(AnnotatedString(text))
                    }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.ContentCopy, "전체복사",
                            modifier = Modifier.size(15.dp), tint = AppColors.textHint)
                    }
                    // 편집 토글 (잠긴 항목은 비활성)
                    IconButton(onClick = { if (!isLocked) editMode = !editMode }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, "편집 토글", modifier = Modifier.size(16.dp),
                            tint = when { isLocked -> AppColors.textHint.copy(alpha = 0.3f); editMode -> AppColors.primary; else -> AppColors.textHint })
                    }
                    // 삭제
                    IconButton(onClick = { if (!isLocked) showDeleteConfirm = true }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, "삭제", modifier = Modifier.size(16.dp),
                            tint = if (isLocked) AppColors.danger.copy(alpha = 0.3f) else AppColors.danger)
                    }
                }
                IconButton(onClick = onToggleExpand, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (isExpanded) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowLeft,
                        "크기 조절", modifier = Modifier.size(16.dp), tint = AppColors.textHint
                    )
                }
                // 상단 저장 (편집창이 길어도 스크롤 없이 저장)
                if (editMode) IconButton(onClick = { doSave() }, enabled = true, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Check, "저장", modifier = Modifier.size(18.dp), tint = AppColors.primary)
                }
                IconButton(onClick = {
                    scope.launch { discardAdds?.invoke() }
                    onDismiss()
                }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, "닫기", modifier = Modifier.size(16.dp), tint = AppColors.textHint)
                }
            }
            HorizontalDivider(color = AppColors.border)

            // 본문
            if (editMode) {
                OutlinedTextField(
                    value = body, onValueChange = { body = it },
                    modifier = Modifier.fillMaxWidth().height(330.dp),
                    placeholder = { Text("메모 내용", style = AppType.body, color = AppColors.textHint) },
                    textStyle = AppType.body.copy(color = AppColors.textPrimary),
                    maxLines = Int.MAX_VALUE,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
            } else {
                val readScroll = rememberScrollState()
                Box(modifier = Modifier.fillMaxWidth().height(330.dp)
                    .border(1.dp, AppColors.border, RoundedCornerShape(4.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(text = body.ifBlank { "" },
                            style = AppType.body.copy(color = AppColors.textPrimary),
                            modifier = Modifier.fillMaxSize().verticalScroll(readScroll))
                    }
                    VerticalScrollbar(adapter = rememberScrollbarAdapter(readScroll),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }

            // 카테고리
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("카테고리", style = AppType.label, modifier = Modifier.width(56.dp))
                var catExpanded by remember { mutableStateOf(false) }
                Box(modifier = Modifier.weight(1f)) {
                    Row(modifier = Modifier.fillMaxWidth().height(34.dp)
                        .background(AppColors.surfaceElevated, RoundedCornerShape(6.dp))
                        .clickable(enabled = editMode) { if (editMode) catExpanded = true }
                        .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(selCat ?: "없음", style = AppType.body,
                            color = if (selCat != null) AppColors.textPrimary else AppColors.textHint,
                            modifier = Modifier.weight(1f))
                        if (editMode) Text("▼", style = AppType.caption, color = AppColors.textHint)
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

            // 첨부파일 (편집 모드에서만 추가 가능)
            if (attachmentRepo != null) {
                HorizontalDivider(color = AppColors.border)
                AttachmentSection(
                    ownerType = "memo", ownerId = ownerId,
                    attachmentRepo = attachmentRepo, dropbox = dropbox,
                    enabled = editMode,
                    onAttachmentChanged = onAttachmentChanged,
                    onCommitDeletesRef = { commitDeletes = it },
                    onDiscardAddsRef   = { discardAdds = it })
            }

            // 날짜 정보 (기존 메모)
            if (!isNew && memo != null) {
                HorizontalDivider(color = AppColors.border)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row {
                        Text("생성일  ", style = AppType.caption, color = AppColors.textHint)
                        Text(dtFmt.format(Date(memo.createdAt)), style = AppType.caption, color = AppColors.textSecondary)
                    }
                    Row {
                        Text("수정일  ", style = AppType.caption, color = AppColors.textHint)
                        Text(dtFmt.format(Date(memo.updatedAt)), style = AppType.caption, color = AppColors.textSecondary)
                    }
                }
            }

            HorizontalDivider(color = AppColors.border)

            // 저장/취소
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = {
                    scope.launch { discardAdds?.invoke() }
                    onDismiss()
                }) { Text("취소", color = AppColors.textHint) }
                if (editMode) {
                    Button(onClick = { doSave() }, shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                        Text(if (isNew) "추가" else "저장", color = Color.White)
                    }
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
            text  = { Text("이 메모를 삭제할까요?\n휴지통으로 이동하며 30일 안에 복구할 수 있어요.", style = AppType.body) },
            confirmButton = {
                Button(onClick = { showDeleteConfirm = false; onDelete() },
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
