package com.done.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.done.app.model.DDayModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 일정 전용 체크박스: 점선 원 테두리 + 시간이 지난 만큼 시계 방향으로 부채꼴 채움, 종료되면 꽉 찬 원에 체크.
 * (할일 체크박스와 구분, 사용자가 누르지 않고 시간에 따라 채워짐)
 */
@Composable
fun EventClockCheckbox(progress: Float, done: Boolean) {
    val primary = AppColors.primary
    val hint = AppColors.textHint
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val stroke = 1.5.dp.toPx()
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
            if (done) {
                drawCircle(primary)
            } else {
                if (progress > 0f) drawArc(primary, startAngle = -90f, sweepAngle = 360f * progress,
                    useCenter = true, topLeft = topLeft, size = arcSize)
                drawArc(if (progress > 0f) primary else hint, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    topLeft = topLeft, size = arcSize,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                            floatArrayOf(2.5.dp.toPx(), 2.dp.toPx()))))
            }
        }
        if (done) Icon(Icons.Default.Check, null, modifier = Modifier.size(11.dp), tint = Color.White)
    }
}

// ── DDayRow (목록 행) ─────────────────────────────────────────────
/** 일정 행: 할일과 같은 형식. 체크박스는 선택 불가이며 종료일이 지나면 자동으로 체크 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EventRow(
    ev: DDayModel,
    isSelected: Boolean,
    categories: List<String>,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    // 1분마다 다시 그려 진행률·완료 체크가 시간에 맞게 바뀌도록
    val now by produceState(java.time.LocalDateTime.now()) {
        while (true) { kotlinx.coroutines.delay(60_000); value = java.time.LocalDateTime.now() }
    }
    val state = ev.eventState(now)            // 0 시작 전 / 1 진행 중 / 2 종료
    val isPast = ev.isDone || state == 2
    val bg = if (isSelected) AppColors.selectedBg else Color.Transparent
    val catClr = ev.category?.let { catColor(categories, it) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp)).background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (catClr != null) {
            Box(Modifier.width(3.dp).height(28.dp).background(catClr, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(8.dp))
        } else Spacer(Modifier.width(11.dp))

        EventClockCheckbox(progress = ev.eventProgress(now), done = isPast)
        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ev.isLocked) Text("🔒 ", style = AppType.body, color = AppColors.textHint)
                Text((if (ev.isForeignZone) "(현지) " else "") + ev.title, style = AppType.body,
                    color = if (isPast) AppColors.textDone else AppColors.textPrimary,
                    textDecoration = if (isPast) TextDecoration.LineThrough else null, maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(5.dp))
                Icon(Icons.Default.DateRange, contentDescription = "일정", tint = AppColors.textHint,
                    modifier = Modifier.size(13.dp))
            }
            if (!ev.category.isNullOrBlank() && catClr != null) {
                Spacer(Modifier.height(3.dp))
                Text(ev.category!!, style = AppType.badge.copy(fontSize = 10.sp), color = catClr)
            }
        }
        Spacer(Modifier.width(8.dp))
        val chip = eventChipText(ev)
        val isToday = ev.dispStart <= LocalDate.now().toString() && ev.dispEnd >= LocalDate.now().toString()
        Box(Modifier.background(
            if (isPast) AppColors.surfaceElevated else if (isToday) AppColors.dueTodayBg else AppColors.dueBg,
            RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
            Text(chip, style = AppType.badge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                color = if (isPast) AppColors.textHint else if (isToday) AppColors.dueTodayText else AppColors.dueText)
        }
        Spacer(Modifier.width(8.dp))
    }
}

/** 우측 칩 문구: "내일 10:00", 여러 날이면 "11/20 10:00 ~ 11/22 09:00" (날짜 대신 오늘/내일/요일 표기는 할일과 동일) */
internal fun eventChipText(ev: DDayModel): String {
    val today = LocalDate.now()
    fun dayLabel(d: String): String {
        val ld = runCatching { LocalDate.parse(d) }.getOrNull() ?: return d
        // 이미 지난 날짜는 "지남" 대신 실제 날짜로 표시
        return if (ld < today) "${ld.monthValue}.${ld.dayOfMonth}(${com.done.app.util.DateUtil.koDow(ld)})"
        else com.done.app.util.DateUtil.formatDisplay(d, null)
    }
    fun t12(t: String): String {
        val h = t.substringBefore(":").toIntOrNull() ?: return t
        val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
        return "${if (h < 12) "오전" else "오후"} $h12:${t.substringAfter(":", "00")}"
    }
    fun part(d: String, t: String?) = dayLabel(d) + (t?.takeIf { it.isNotBlank() }?.let { " ${t12(it)}" } ?: "")
    val st = ev.dispStartTime?.takeIf { it.isNotBlank() }
    val s = part(ev.dispStart, st)
    if (ev.dispEnd == ev.dispStart) return s
    val e = part(ev.dispEnd, if (st != null) (ev.dispEndTime?.takeIf { it.isNotBlank() }) else null)
    return "$s ~ $e"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DDayRow(
    dday: DDayModel,
    isSelected: Boolean,
    categories: List<String> = emptyList(),
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEdit: () -> Unit = {}
) {
    if (dday.isEvent) {
        EventRow(dday, isSelected, categories, onClick, onLongClick)
        return
    }
    val today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    val isPast = dday.isDone || dday.dday < today
    // 일정: D-N 대신 시작 시각(또는 "종일")을 보여 주고, 끝나면 "완료"
    val label = when {
        isPast -> "완료"
        dday.isEvent -> dday.dispStartTime?.takeIf { it.isNotBlank() } ?: "종일"
        else -> dday.dDayLabel()
    }
    val labelColor = when {
        isPast             -> AppColors.textHint
        dday.isEvent       -> AppColors.accent
        label == "D-0"     -> Color(0xFFC62828)
        label.startsWith("D-") -> AppColors.accent
        else               -> Color(0xFFC62828)
    }
    val bg = if (isSelected) AppColors.selectedBg else Color.Transparent
    val catClr = dday.category?.let { catColor(categories, it) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 카테고리 왼쪽 컬러 바 (TaskRow와 동일한 방식)
        if (catClr != null) {
            Box(Modifier.width(3.dp).height(28.dp).background(catClr, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(8.dp))
        } else {
            Spacer(Modifier.width(11.dp))
        }

        // D-N 뱃지 (고정 너비, 지난 경우 "완료" + 줄처짐)
        Box(
            modifier = Modifier
                .background(AppColors.accentLight, RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp)
                .widthIn(min = 44.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, style = AppType.badge.copy(
                fontWeight = FontWeight.Bold,
                textDecoration = if (isPast) TextDecoration.LineThrough else TextDecoration.None
            ), color = labelColor)
        }
        Spacer(Modifier.width(10.dp))

        // 제목
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (dday.isLocked) Text("🔒 ", style = AppType.body, color = AppColors.textHint)
            Text(
                dday.title,
                style = AppType.body.copy(
                    textDecoration = if (isPast) TextDecoration.LineThrough else TextDecoration.None
                ),
                color = if (isPast) AppColors.textSecondary else AppColors.textPrimary,
                maxLines = 1
            )
        }

        Spacer(Modifier.width(8.dp))
        // 날짜 칩 (우측, 지난 경우 "지남")
        val dispFmt = DateTimeFormatter.ofPattern("yy.MM.dd(E)", java.util.Locale.KOREAN)
        val dispDate = if (isPast) "지남" else runCatching {
            LocalDate.parse(if (dday.isEvent) dday.dispStart else dday.dday, DateTimeFormatter.ofPattern("yyyy-MM-dd")).format(dispFmt)
        }.getOrDefault(dday.dday)
        Box(
            modifier = Modifier
                .background(AppColors.accentLight, RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
            Text(dispDate, style = AppType.label.copy(fontSize = 9.sp), color = labelColor)
        }
        Spacer(Modifier.width(8.dp))
    }
}

// ── DDayDialog (추가/편집) ────────────────────────────────────────
@Composable
fun DDayDialog(
    dday: DDayModel?,
    categories: List<String>,
    onDismiss: () -> Unit,
    onSave: (DDayModel) -> Unit,
    onDelete: ((DDayModel) -> Unit)? = null
) {
    var title    by remember { mutableStateOf(dday?.title ?: "") }
    var note     by remember { mutableStateOf(dday?.note ?: "") }
    var ddayDate by remember { mutableStateOf(dday?.dday ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))) }
    var selCat   by remember { mutableStateOf(dday?.category) }
    var titleErr by remember { mutableStateOf("") }
    var showCatDropdown by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = AppColors.surface, tonalElevation = 4.dp) {
            Column(
                modifier = Modifier.width(420.dp).padding(24.dp)
                    .verticalScroll(scrollState)
            ) {
                // 헤더
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (dday == null) "D-Day 추가" else "D-Day 편집",
                        style = AppType.title, modifier = Modifier.weight(1f))
                    if (dday != null && onDelete != null) {
                        IconButton(onClick = { onDelete(dday) }) {
                            Icon(Icons.Default.Delete, null, tint = AppColors.danger)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                // 제목
                OutlinedTextField(
                    value = title, onValueChange = { title = it; titleErr = "" },
                    label = { Text("D-Day 제목") },
                    isError = titleErr.isNotEmpty(),
                    supportingText = if (titleErr.isNotEmpty()) {{ Text(titleErr) }} else null,
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(Modifier.height(10.dp))

                // 메모
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("메모 (선택)") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4
                )
                Spacer(Modifier.height(10.dp))

                // D-Day 날짜 + 카테고리 (같은 줄)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top) {
                    DatePickerField(
                        value = ddayDate,
                        onValueChange = { ddayDate = it },
                        label = "D-Day 날짜",
                        enabled = true,
                        modifier = Modifier.weight(1f),
                        onOpen = { scope.launch { kotlinx.coroutines.delay(100); scrollState.animateScrollTo(Int.MAX_VALUE) } }
                    )
                    // 카테고리 드롭다운
                    FormField("카테고리", modifier = Modifier.weight(1f)) {
                        Box {
                            OutlinedButton(
                                onClick = { showCatDropdown = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, AppColors.border)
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
                Spacer(Modifier.height(16.dp))

                // 버튼
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("취소") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        if (title.isBlank()) { titleErr = "제목을 입력해주세요"; return@Button }
                        val result = dday?.copy(
                            title = title.trim(), note = note.trim(),
                            dday = ddayDate, category = selCat
                        ) ?: DDayModel(
                            title = title.trim(), note = note.trim(),
                            dday = ddayDate, category = selCat
                        )
                        onSave(result)
                    }) { Text(if (dday == null) "추가" else "저장") }
                }
            }
        }
    }
}

// ── DDayDetailPanel (TaskDetailPanel과 동일한 구조)
@Composable
fun DDayDetailPanel(
    dday: DDayModel,
    onDismiss: () -> Unit,
    onEdit: () -> Unit
) {
    val today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    val label = if (dday.isEvent) "일정" else dday.dDayLabel()
    val isPast = dday.dday < today
    val labelColor = when {
        isPast             -> AppColors.textHint
        dday.isEvent       -> AppColors.accent
        label == "D-0"     -> Color(0xFFC62828)
        label.startsWith("D-") -> AppColors.accent
        else               -> Color(0xFFC62828)
    }

    Card(modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.surfaceElevated),
        elevation = CardDefaults.cardElevation(12.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 헤더: 제목 + X 닫기
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dday.title, style = AppType.title.copy(fontSize = 15.sp),
                    modifier = Modifier.weight(1f),
                    color = if (isPast) AppColors.textDone else AppColors.textPrimary,
                    textDecoration = if (isPast) TextDecoration.LineThrough else TextDecoration.None)
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, null, modifier = Modifier.size(14.dp), tint = AppColors.textHint)
                }
            }
            HorizontalDivider(color = AppColors.border)

            // D-N 뱃지 + D-Day 날짜
            val dispFmt = DateTimeFormatter.ofPattern("yyyy년 M월 d일(E)", java.util.Locale.KOREAN)
            val dispDate = runCatching {
                LocalDate.parse(dday.dday, DateTimeFormatter.ofPattern("yyyy-MM-dd")).format(dispFmt)
            }.getOrDefault(dday.dday)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier
                    .background(AppColors.accentLight, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(label, style = AppType.badge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp), color = labelColor)
                }
                Spacer(Modifier.width(10.dp))
                if (dday.isEvent) {
                    Text(dday.eventWhenText(), style = AppType.body, color = AppColors.textSecondary)
                } else {
                    Text("D-Day  ", style = AppType.caption, color = AppColors.textHint)
                    Text(dispDate, style = AppType.body, color = AppColors.textSecondary)
                }
            }

            // 완료일 (날짜 지난 경우)
            if (isPast) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null,
                        modifier = Modifier.size(13.dp), tint = AppColors.accent)
                    Spacer(Modifier.width(8.dp))
                    Text("완료  ", style = AppType.caption, color = AppColors.textHint)
                    Box(modifier = Modifier.background(AppColors.accentLight, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(dispDate, style = AppType.badge, color = AppColors.accent,
                            fontWeight = FontWeight.Medium)
                    }
                }
            }

            // 카테고리
            if (!dday.category.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(4.dp).height(14.dp)
                        .background(AppColors.accent, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text(dday.category!!, style = AppType.body, color = AppColors.textSecondary)
                }
            }

            // 메모
            if (dday.note.isNotBlank()) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Notes, null,
                        modifier = Modifier.size(13.dp).padding(top = 1.dp), tint = AppColors.textHint)
                    Spacer(Modifier.width(8.dp))
                    Text(dday.note, style = AppType.body, color = AppColors.textSecondary)
                }
            }

            // 편집 버튼 (하단 중앙, TaskDetailPanel과 동일)
            HorizontalDivider(color = AppColors.border)
            Row(modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onEdit)
                .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Default.Edit, null, modifier = Modifier.size(13.dp), tint = AppColors.primary)
                Spacer(Modifier.width(6.dp))
                Text("편집", style = AppType.body, color = AppColors.primary,
                    fontWeight = FontWeight.Medium)
            }
        }
    }
}
