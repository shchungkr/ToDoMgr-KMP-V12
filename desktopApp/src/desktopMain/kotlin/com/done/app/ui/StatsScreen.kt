package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.done.app.util.*

/** 통계 화면: 설정의 기본보기 기간에 맞춰 할일/체크리스트/D-Day 현황과 주간운동 기록을 보여준다. */
@Composable
fun StatsScreen(
    taskRepo: com.done.app.data.DesktopTaskRepository?,
    checklistRepo: com.done.app.data.DesktopChecklistRepository?,
    ddayRepo: com.done.app.data.DesktopDDayRepository?,
    repeatSettings: RepeatSettingsStore?,
    categoryOrder: List<String> = emptyList(),
    onOpenList: (StatsListFilter) -> Unit = {}
) {
    var result by remember { mutableStateOf<StatsResult?>(null) }
    var detail by remember { mutableStateOf<Pair<String, List<StatItem>>?>(null) }

    LaunchedEffect(Unit) {
        val range = repeatSettings?.getViewRange() ?: "prev_next"
        val items = mutableListOf<StatItem>()
        taskRepo?.getAll()?.forEach {
            items += StatItem(StatsCalc.KIND_TASK, it.isDone, it.dueDate, it.dueTime, it.completedAt, it.category, it.title, it.id)
        }
        val cls = checklistRepo?.getAll() ?: emptyList()
        cls.forEach {
            items += StatItem(StatsCalc.KIND_CHECKLIST, it.isDone, it.dueDate, null, it.completedAt, it.category, it.title, it.id)
        }
        ddayRepo?.getAll()?.forEach {
            // D-Day 는 날짜가 지나면 자동 완료되므로 기한초과 판정에서 제외(completedAt 미사용)
            items += StatItem(StatsCalc.KIND_DDAY, it.isDone, it.dday, null, null, it.category, it.title, it.id)
        }
        // 주간운동: 기간 안에 있는 '주간운동' 체크리스트의 하위항목 메모
        val r = StatsCalc.range(range)
        val memos = mutableListOf<String?>()
        cls.filter { it.title == "주간운동" && StatsCalc.inRange(it.dueDate, r) }.forEach { c ->
            checklistRepo?.getItems(c.id)?.forEach { memos += it.memo }
        }
        result = StatsCalc.compute(items, memos, range, categoryOrder)
    }

    Column(
        modifier = Modifier.fillMaxSize().background(AppColors.bg)
            .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("통계", style = AppType.heading)
        val res = result
        if (res == null) {
            Text("불러오는 중…", style = AppType.body, color = AppColors.textHint)
            return@Column
        }
        Text("집계 기간: ${res.rangeText}  ·  설정 > 기본보기 기간 기준",
            style = AppType.caption, color = AppColors.textSecondary)
        Text("잔여 = 아직 안 끝낸 건수  ·  기한초과 = 마감 후 완료 + 마감이 지났는데 미완료인 건수  ·  숫자를 누르면 목록 표시",
            style = AppType.caption, color = AppColors.textHint)

        StatsCard("종류별 현황") {
            StatsTable(res.byKind, "유형",
                onOpen = { r -> detail = "잔여 · 종류: ${r.label}" to StatsCalc.openFor(res, r.label, false) },
                onLate = { r -> detail = "기한초과 · 종류: ${r.label}" to StatsCalc.lateFor(res, r.label, false) })
        }
        StatsCard("카테고리별 현황") {
            if (res.byCategory.isEmpty()) Text("데이터가 없어요", style = AppType.caption, color = AppColors.textHint)
            else StatsTable(res.byCategory, "카테고리", grandTotal = res.byKind.lastOrNull()?.total ?: 0,
                onOpen = { r -> detail = "잔여 · 카테고리: ${r.label}" to StatsCalc.openFor(res, r.label, true) },
                onLate = { r -> detail = "기한초과 · 카테고리: ${r.label}" to StatsCalc.lateFor(res, r.label, true) })
        }
        detail?.let { (title, list) ->
            AlertDialog(
                onDismissRequest = { detail = null },
                title = { Text("$title (${list.size}건)", style = AppType.title) },
                text = {
                    Column(modifier = Modifier.width(460.dp).heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.forEach { it2 ->
                            val tag = when {
                                it2.isDone -> "늦게 완료"
                                StatsCalc.isOverdue(it2) -> "미완료 지연"
                                else -> "미완료"
                            }
                            val d = it2.dueDate?.takeIf { x -> x.isNotBlank() }
                            Row(verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                                    // 누르면 이 목록의 항목들만 홈 화면에 표시
                                    .clickable { detail = null; onOpenList(StatsCalc.toFilter("$title (${list.size}건)", list)) }) {
                                Text(tag, style = AppType.caption,
                                    color = when (tag) { "미완료 지연" -> AppColors.danger; "늦게 완료" -> AppColors.warning; else -> AppColors.textSecondary },
                                    modifier = Modifier.width(72.dp))
                                Text(it2.title.ifBlank { "(제목 없음)" }, style = AppType.body,
                                    maxLines = 1, modifier = Modifier.weight(1f))
                                // 우측 열을 고정 폭으로 두어 위아래 행의 정렬을 맞춘다
                                Text(it2.kind, style = AppType.caption, color = AppColors.textSecondary,
                                    maxLines = 1, modifier = Modifier.width(72.dp))
                                // 숫자 폭이 일정한 글꼴로 날짜 열이 정확히 맞도록
                                Text(d ?: "-", style = AppType.caption.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                                    color = AppColors.textSecondary, maxLines = 1, textAlign = TextAlign.End,
                                    modifier = Modifier.width(84.dp))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { detail = null }) { Text("닫기") } }
            )
        }

        StatsCard("주간운동") {
            if (res.exerciseTotal == 0) Text("기록된 운동이 없어요", style = AppType.caption, color = AppColors.textHint)
            else {
                Text("기록된 운동 ${res.exerciseTotal}건 기준 (분량 제외, 요일·운동종류만 집계)",
                    style = AppType.caption, color = AppColors.textSecondary)
                // 두 표의 높이를 같게: 행이 적은 표는 행 높이를 키워서 맞춘다
                val bodyH = 28.dp * maxOf(res.byWeekday.size, res.byActivity.size)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                    CountTable("요일별", "요일", res.byWeekday, bodyH, Modifier.weight(1f))
                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(AppColors.textHint.copy(alpha = 0.6f)))
                    CountTable("운동종류별", "운동종류", res.byActivity, bodyH, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StatsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(AppColors.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = AppType.title)
        content()
    }
}

/** 종류별(grandTotal=null): 유형·전체·완료·완료율·기한초과율 / 카테고리별(grandTotal 지정): 카테고리·전체·비중·완료율·기한초과율 */
@Composable
private fun StatsTable(rows: List<StatRow>, firstHeader: String, grandTotal: Int? = null,
                       onOpen: (StatRow) -> Unit = {}, onLate: (StatRow) -> Unit = {}) {
    val headers = if (grandTotal == null) listOf("전체", "완료", "잔여", "기한초과")
                  else listOf("전체", "비중", "잔여", "기한초과")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Text(firstHeader, style = AppType.label, modifier = Modifier.weight(1.3f))
        headers.forEach {
            Text(it, style = AppType.label, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
    rows.forEach { r ->
        val bold = r.label == "전체"
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .then(if (bold) Modifier.clip(RoundedCornerShape(6.dp)).background(AppColors.surfaceElevated) else Modifier)
                .padding(horizontal = 6.dp, vertical = 5.dp)) {
            val fw = if (bold) FontWeight.Bold else FontWeight.Normal
            Text(r.label, style = AppType.body, fontWeight = fw, modifier = Modifier.weight(1.3f))
            Text("${r.total}", style = AppType.body, fontWeight = fw, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            if (grandTotal == null) Text("${r.done}", style = AppType.body, fontWeight = fw, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            else Pct(StatsCalc.pct(r.total, grandTotal), AppColors.textPrimary, Modifier.weight(1f))
            // 잔여 = 미완료 건수, 기한초과 = 마감 후 완료 + 마감이 지났는데 미완료 건수 (누르면 목록 표시)
            val remain = r.total - r.done
            val late = r.lateDone + r.overdue
            CountLink(remain, AppColors.primary, Modifier.weight(1f), onClick = { onOpen(r) })
            CountLink(late, AppColors.warning, Modifier.weight(1f), onClick = { onLate(r) })
        }
    }
}

@Composable
private fun Pct(percent: Int, color: Color, modifier: Modifier) {
    Text("$percent%", style = AppType.body, color = color, textAlign = TextAlign.End, modifier = modifier)
}

@Composable
private fun CountLink(n: Int, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Text("$n", style = AppType.body, color = if (n == 0) AppColors.textHint else color,
        textAlign = TextAlign.End,
        modifier = if (n > 0) modifier.clickable { onClick() } else modifier)
}

@Composable
private fun CountTable(title: String, firstHeader: String, rows: List<CountRow>,
                       bodyHeight: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    Column(modifier = modifier) {
        Text(title, style = AppType.body, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 4.dp))
        Row(modifier = Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(firstHeader, style = AppType.label, modifier = Modifier.weight(1.3f))
            Text("건수", style = AppType.label, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            Text("비율", style = AppType.label, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        val rowH = bodyHeight / rows.size
        rows.forEach { r ->
            Row(modifier = Modifier.fillMaxWidth().height(rowH), verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, style = AppType.body, maxLines = 1, modifier = Modifier.weight(1.3f))
                Text("${r.count}", style = AppType.body, textAlign = TextAlign.End,
                    color = if (r.count == 0) AppColors.textHint else AppColors.textPrimary,
                    modifier = Modifier.weight(1f))
                Text("${r.percent}%", style = AppType.body, textAlign = TextAlign.End,
                    color = if (r.count == 0) AppColors.textHint else AppColors.textPrimary,
                    modifier = Modifier.weight(1f))
            }
        }
    }
}
