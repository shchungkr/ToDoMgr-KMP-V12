package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.done.app.viewmodel.BulkEdit
import com.done.app.viewmodel.HomeViewModel
import kotlinx.coroutines.launch

/**
 * 일괄 변경 창 (데스크탑)
 *  1) 대상: 선택한 항목 또는 제목 정규식 + 유형·카테고리·완료 포함 조건
 *  2) 작업: 카테고리 / 날짜 ±N일 / 시간 지정·삭제 / 완료·미완료
 *  3) 미리보기: 바뀌는 내용, 해당 없는 항목은 회색으로 사유 표시, 체크 해제로 제외
 *  4) 적용 → 되돌리기 가능 (마지막 일괄 변경 1건)
 */
private enum class BulkOpKind(val label: String) {
    CAT("카테고리"), SHIFT("날짜"), TIME("시간"), DONE("완료 처리"), TITLE("제목 바꾸기"), NOTE("메모 덧붙이기"), DELETE("삭제")
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BulkEditDialog(
    vm: HomeViewModel,
    categories: List<String>,
    preselected: Set<String>,
    initialPattern: String,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
    onApplied: (BulkEdit.Undo, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<BulkEdit.Target>>(emptyList()) }
    LaunchedEffect(Unit) { all = vm.bulkTargets() }
    val lastBulk by vm.lastBulk.collectAsState()

    // ── 대상 조건
    var useSel by remember { mutableStateOf(preselected.isNotEmpty()) }
    var pattern by remember { mutableStateOf(initialPattern) }
    var kinds by remember { mutableStateOf(BulkEdit.Kind.values().toSet()) }
    var includeDone by remember { mutableStateOf(false) }
    var catFilter by remember { mutableStateOf<String?>(null) }      // null = 전체, "" = 미지정
    // ── 작업
    var opKind by remember { mutableStateOf<BulkOpKind?>(null) }     // 먼저 목록에서 고르고 나중에 정해도 됨
    var catValue by remember { mutableStateOf<String?>(null) }       // null = 아직 안 고름, "" = 해제
    var newCat by remember { mutableStateOf("") }
    var shiftText by remember { mutableStateOf("1") }
    var timeText by remember { mutableStateOf("") }
    var timeClear by remember { mutableStateOf(false) }
    var doneValue by remember { mutableStateOf(true) }
    var dateSet by remember { mutableStateOf(false) }                // false = ±N일, true = 특정 날짜
    var setDate by remember { mutableStateOf("") }                   // yyyy-MM-dd
    var findText by remember { mutableStateOf("") }                  // 제목 바꾸기: 찾을 정규식 (비우면 대상 정규식)
    var replText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var noteFront by remember { mutableStateOf(false) }
    var excluded by remember { mutableStateOf<Set<String>>(emptySet()) }

    val regex = BulkEdit.compile(pattern)
    val badRegex = !useSel && pattern.isNotBlank() && regex == null
    val matched = remember(all, useSel, pattern, kinds, includeDone, catFilter) {
        if (useSel) all.filter { it.key in preselected }
        else if (regex == null) emptyList()
        else all.filter { t ->
            t.kind in kinds && (includeDone || !t.isDone) &&
                (catFilter == null || (catFilter == "" && t.category.isNullOrBlank()) || t.category == catFilter) &&
                regex.containsMatchIn(t.title)
        }.sortedWith(compareBy<BulkEdit.Target> { it.date ?: "9999" }.thenBy { it.title })
    }
    val normTime = timeText.trim().let { s ->
        Regex("""^(\d{1,2}):?(\d{2})$""").find(s)?.let { m ->
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (h in 0..23 && mi in 0..59) "%02d:%02d".format(h, mi) else null
        }
    }
    val op: BulkEdit.Op? = when (opKind) {
        null -> null
        BulkOpKind.DELETE -> BulkEdit.Op.Delete
        BulkOpKind.CAT -> when {
            newCat.isNotBlank() -> BulkEdit.Op.Category(newCat.trim())
            catValue == "" -> BulkEdit.Op.Category(null)
            catValue != null -> BulkEdit.Op.Category(catValue)
            else -> null
        }
        BulkOpKind.SHIFT -> if (dateSet) setDate.takeIf { it.isNotBlank() }?.let { BulkEdit.Op.SetDate(it) }
            else shiftText.trim().removePrefix("+").toIntOrNull()?.takeIf { it != 0 }?.let { BulkEdit.Op.ShiftDate(it) }
        BulkOpKind.TITLE -> (if (findText.isNotBlank()) BulkEdit.compile(findText) else null)
            ?.let { BulkEdit.Op.ReplaceTitle(it, replText) }
        BulkOpKind.NOTE -> noteText.trim().takeIf { it.isNotEmpty() }?.let { BulkEdit.Op.AppendNote(it, noteFront) }
        BulkOpKind.TIME -> if (timeClear) BulkEdit.Op.SetTime(null) else normTime?.let { BulkEdit.Op.SetTime(it) }
        BulkOpKind.DONE -> BulkEdit.Op.SetDone(doneValue)
    }
    val plans = remember(matched, op) {
        if (op == null) emptyList() else matched.map { BulkEdit.plan(it, op) }
            .sortedBy { if (it.after != null) 0 else 1 }
    }
    val willApply = plans.filter { it.after != null && it.target.key !in excluded }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(760.dp).heightIn(max = 700.dp)
            .clip(RoundedCornerShape(12.dp)).background(AppColors.surfaceElevated)
            .padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("일괄 변경", style = AppType.title, color = AppColors.textPrimary, modifier = Modifier.weight(1f))
                lastBulk?.let { u ->
                    TextButton(onClick = { scope.launch { vm.bulkUndo(u); onChanged(); all = vm.bulkTargets() } }) {
                        Text("↶ 마지막 변경 되돌리기 (${u.label})", style = AppType.caption, color = AppColors.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // ── 1. 대상
            Text("대상", style = AppType.label, color = AppColors.textHint)
            Spacer(Modifier.height(4.dp))
            if (preselected.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BulkChip("선택한 ${preselected.size}개", useSel) { useSel = true; excluded = emptySet() }
                    BulkChip("정규식으로 찾기", !useSel) { useSel = false; excluded = emptySet() }
                }
                Spacer(Modifier.height(6.dp))
            }
            if (!useSel) {
                BulkField(pattern, { pattern = it; excluded = emptySet() }, "제목 정규식  예) ^주간보고   \\(\\d+주차\\)$   회의|미팅",
                    Modifier.fillMaxWidth(), isError = badRegex)
                if (badRegex) Text("정규식 형식이 올바르지 않아요", style = AppType.label, color = AppColors.danger)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()) {
                    BulkEdit.Kind.values().forEach { k ->
                        BulkChip("${k.icon} ${k.label}", k in kinds) { kinds = if (k in kinds) kinds - k else kinds + k }
                    }
                    Spacer(Modifier.width(8.dp))
                    BulkChip("완료 포함", includeDone) { includeDone = !includeDone }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()) {
                    Text("바꾸기 전 카테고리", style = AppType.label, color = AppColors.textHint,
                        modifier = Modifier.padding(top = 5.dp, end = 2.dp))
                    BulkChip("전체", catFilter == null) { catFilter = null }
                    BulkChip("미지정", catFilter == "") { catFilter = "" }
                    categories.forEach { c -> BulkChip(c, catFilter == c) { catFilter = c } }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ── 2. 작업
            Text("바꿀 내용", style = AppType.label, color = AppColors.textHint)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BulkOpKind.values().forEach { k ->
                    BulkChip(k.label, opKind == k, danger = k == BulkOpKind.DELETE) {
                        opKind = if (opKind == k) null else k
                        // 제목 바꾸기: 찾을 정규식 칸이 비어 있으면 대상 정규식을 그대로 채워 둠 (고쳐 쓸 수 있음)
                        if (opKind == BulkOpKind.TITLE && findText.isBlank() && pattern.isNotBlank()) findText = pattern
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            when (opKind) {
                null -> Text("목록에서 바꿀 항목을 먼저 고른 뒤 정해도 돼요", style = AppType.label, color = AppColors.textHint)
                BulkOpKind.DELETE -> Text("고른 항목을 휴지통으로 옮겨요 (반복은 이 회차만, 실행 취소하면 휴지통에서 복구)",
                    style = AppType.label, color = AppColors.danger)
                BulkOpKind.CAT -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    (categories + "").forEach { c ->
                        BulkChip(if (c.isEmpty()) "카테고리 해제" else c, catValue == c && newCat.isBlank()) { catValue = c; newCat = "" }
                    }
                    BulkField(newCat, { newCat = it.take(6) }, "새 카테고리", Modifier.width(120.dp))
                }
                BulkOpKind.SHIFT -> Column {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    BulkChip("±N일 이동", !dateSet) { dateSet = false }
                    Spacer(Modifier.width(6.dp))
                    BulkChip("특정 날짜로", dateSet) { dateSet = true }
                  }
                  Spacer(Modifier.height(6.dp))
                  if (dateSet) Row(verticalAlignment = Alignment.CenterVertically) {
                    DatePickerField(value = setDate, onValueChange = { setDate = it }, label = "", modifier = Modifier.width(220.dp))
                    Text("  할일·체크리스트는 마감일(시작일은 같은 간격 유지), 일정은 시작일(종료일 같이)",
                        style = AppType.label, color = AppColors.textHint)
                  } else Row(verticalAlignment = Alignment.CenterVertically) {
                    listOf(-7, -1, 1, 7).forEach { n ->
                        BulkChip(if (n > 0) "+${n}일" else "${n}일", shiftText == n.toString()) { shiftText = n.toString() }
                        Spacer(Modifier.width(6.dp))
                    }
                    BulkField(shiftText, { shiftText = it.take(4) }, "±일", Modifier.width(70.dp))
                    Text("  일  (할일·체크리스트는 시작·마감 함께, 일정은 시작·종료 함께)", style = AppType.label, color = AppColors.textHint)
                  }
                }
                BulkOpKind.TITLE -> {
                    val badFind = findText.isNotBlank() && BulkEdit.compile(findText) == null
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BulkField(findText, { findText = it }, "찾을 정규식",
                            Modifier.width(260.dp), isError = badFind)
                        Text("  →  ", style = AppType.caption, color = AppColors.textHint)
                        BulkField(replText, { replText = it }, "바꿀 내용 (비우면 지움, \$1 = 첫 괄호)", Modifier.width(260.dp))
                    }
                    Text("예) 찾기 (\\d+)주차 → 바꾸기 W\$1   ·   찾기 ^\\[임시\\]\\s* → 바꾸기 (비움)",
                        style = AppType.label, color = AppColors.textHint)
                }
                BulkOpKind.NOTE -> Row(verticalAlignment = Alignment.CenterVertically) {
                    BulkChip("뒤에", !noteFront) { noteFront = false }
                    Spacer(Modifier.width(6.dp))
                    BulkChip("앞에", noteFront) { noteFront = true }
                    Spacer(Modifier.width(10.dp))
                    BulkField(noteText, { noteText = it }, "덧붙일 내용 (한 줄로 추가, 이미 들어 있으면 건너뜀)", Modifier.width(420.dp))
                }
                BulkOpKind.TIME -> Row(verticalAlignment = Alignment.CenterVertically) {
                    BulkChip("시간 지정", !timeClear) { timeClear = false }
                    Spacer(Modifier.width(6.dp))
                    BulkChip("시간 삭제", timeClear) { timeClear = true }
                    if (!timeClear) {
                        Spacer(Modifier.width(10.dp))
                        BulkField(timeText, { timeText = it.take(5) }, "14:30", Modifier.width(80.dp),
                            isError = timeText.isNotBlank() && normTime == null)
                        Text("  ${normTime?.let { BulkEdit.t(it) } ?: "24시간 형식으로 입력"}   (일정은 길이 유지, 종일이면 1시간)",
                            style = AppType.label, color = AppColors.textHint)
                    }
                }
                BulkOpKind.DONE -> Row {
                    BulkChip("완료로", doneValue) { doneValue = true }
                    Spacer(Modifier.width(6.dp))
                    BulkChip("미완료로", !doneValue) { doneValue = false }
                    Text("   일정·D-Day 는 날짜로 자동 처리돼서 제외 · 주간운동 다음 주 자동 생성은 안 함",
                        style = AppType.label, color = AppColors.textHint, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
            Spacer(Modifier.height(12.dp))

            // ── 3. 미리보기
            val skip = plans.count { it.after == null }
            val picked = matched.count { it.key !in excluded }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                        !useSel && pattern.isBlank() -> "정규식을 입력하면 걸리는 항목이 보여요"
                        op == null -> "${matched.size}개 찾음 · ${picked}개 고름"
                        else -> "${matched.size}개 중 ${willApply.size}개 ${if (opKind == BulkOpKind.DELETE) "삭제" else "변경"}" +
                            (if (skip > 0) " · ${skip}개 해당 없음" else "") +
                            (if (excluded.isNotEmpty()) " · ${excluded.size}개 뺌" else "")
                    }, style = AppType.label, color = AppColors.textSecondary, modifier = Modifier.weight(1f))
                if (matched.isNotEmpty()) {
                    TextButton(onClick = { excluded = emptySet() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("전체 선택", style = AppType.label, color = AppColors.primary) }
                    TextButton(onClick = { excluded = matched.map { it.key }.toSet() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("전체 해제", style = AppType.label, color = AppColors.primary) }
                }
            }
            Spacer(Modifier.height(4.dp))
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 120.dp, max = 330.dp).fillMaxWidth()
                .border(1.dp, AppColors.border, RoundedCornerShape(8.dp))) {
                val rows: List<Pair<BulkEdit.Target, BulkEdit.Plan?>> =
                    if (op == null) matched.map { it to null } else plans.map { it.target to it }
                items(rows, key = { it.first.key }) { (tg, p) ->
                    // 바꿀 내용을 정하기 전에도 고를 수 있음. 정한 뒤엔 적용 가능한 항목만
                    val can = if (p == null) true else p.after != null
                    val on = can && tg.key !in excluded
                    Row(Modifier.fillMaxWidth()
                        .clickable(enabled = can) { excluded = if (tg.key in excluded) excluded - tg.key else excluded + tg.key }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = on, onCheckedChange = null, enabled = can, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tg.kind.icon, style = AppType.caption, color = AppColors.textSecondary, modifier = Modifier.width(16.dp))
                        Text(tg.title, style = AppType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (p == null || can) AppColors.textPrimary else AppColors.textHint,
                            modifier = Modifier.weight(1f))
                        Text(BulkEdit.d(tg.date), style = AppType.label, color = AppColors.textHint, modifier = Modifier.width(70.dp))
                        Text(when { p == null -> tg.category ?: ""; can -> p.desc; else -> "해당 없음 · ${p.reason}" },
                            style = AppType.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = when { p == null -> AppColors.textSecondary; !can -> AppColors.textHint
                                opKind == BulkOpKind.DELETE -> AppColors.danger; else -> AppColors.primary },
                            modifier = Modifier.width(260.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("반복 항목은 찾은 회차만 바뀌어요 · 잠긴 항목은 제외", style = AppType.label, color = AppColors.textHint,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("닫기", style = AppType.caption) }
                Spacer(Modifier.width(6.dp))
                val isDel = opKind == BulkOpKind.DELETE
                Button(enabled = op != null && willApply.isNotEmpty(),
                    colors = if (isDel) ButtonDefaults.buttonColors(containerColor = AppColors.danger) else ButtonDefaults.buttonColors(),
                    onClick = {
                    val k = opKind ?: return@Button
                    val label = "${k.label} ${willApply.size}개"
                    val msg = if (isDel) "${willApply.size}개 항목을 휴지통으로 옮겼어요" else "${willApply.size}개 항목을 바꿨어요 (${k.label})"
                    scope.launch {
                        val u = vm.bulkApply(willApply, label, msg)
                        onChanged()
                        onApplied(u, msg)
                    }
                }) { Text(if (isDel) "${willApply.size}개 삭제" else "${willApply.size}개 적용", style = AppType.caption) }
            }
        }
    }
}

@Composable
private fun BulkChip(text: String, on: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val c = if (danger) AppColors.danger else AppColors.primary
    Box(Modifier.clip(RoundedCornerShape(14.dp))
        .background(if (on) c else AppColors.surface)
        .border(1.dp, if (on) c else AppColors.border, RoundedCornerShape(14.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = AppType.caption, color = if (on) Color.White else if (danger) AppColors.danger else AppColors.textPrimary)
    }
}

@Composable
private fun BulkField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier, isError: Boolean = false) {
    Box(modifier.height(30.dp)
        .background(AppColors.surface, RoundedCornerShape(6.dp))
        .border(1.dp, if (isError) AppColors.danger else AppColors.border, RoundedCornerShape(6.dp))
        .padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
        BasicTextField(value = value, onValueChange = onChange, singleLine = true,
            textStyle = AppType.caption.copy(color = AppColors.textPrimary),
            cursorBrush = SolidColor(AppColors.primary), modifier = Modifier.fillMaxWidth())
        if (value.isEmpty()) Text(hint, style = AppType.caption, color = AppColors.textHint, maxLines = 1)
    }
}
