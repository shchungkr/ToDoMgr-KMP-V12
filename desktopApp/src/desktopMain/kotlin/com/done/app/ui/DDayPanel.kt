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
    onDelete: ((DDayModel) -> Unit)? = null
) {
    var title    by remember(dday?.id) { mutableStateOf(dday?.title ?: "") }
    var note     by remember(dday?.id) { mutableStateOf(dday?.note ?: "") }
    var ddayDate by remember(dday?.id) { mutableStateOf(
        dday?.dday ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    )}
    var selCat   by remember(dday?.id) { mutableStateOf(dday?.category) }
    var titleErr by remember(dday?.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val isNew = dday == null
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxHeight().width(panelWidth).background(AppColors.surface)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 헤더
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNew) "D-Day 추가" else "D-Day 편집",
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
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, "닫기", modifier = Modifier.size(16.dp), tint = AppColors.textHint)
                }
            }
            HorizontalDivider(color = AppColors.border)

            // 제목
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("제목 *", style = AppType.label)
                OutlinedTextField(
                    value = title, onValueChange = { title = it; titleErr = false },
                    placeholder = { Text("D-Day 제목", style = AppType.caption, color = AppColors.textHint) },
                    isError = titleErr, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = AppType.body, shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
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

            // D-Day 날짜 + 카테고리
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

            HorizontalDivider(color = AppColors.border)

            // 저장/취소
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text("취소", color = AppColors.textHint) }
                Button(onClick = {
                    if (title.isBlank()) { titleErr = true; return@Button }
                    val result = dday?.copy(title = title.trim(), note = note.trim(),
                        dday = ddayDate, category = selCat)
                        ?: DDayModel(title = title.trim(), note = note.trim(),
                            dday = ddayDate, category = selCat)
                    onSave(result)
                }, shape = RoundedCornerShape(6.dp),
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
