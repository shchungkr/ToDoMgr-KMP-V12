package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 제목 자동완성 (안드로이드와 같은 규칙)
 *  - 할일 ○ · 체크리스트 ☰ · 일정/D-Day ▣ 제목을 섞어서, 입력한 글자가 들어간 것을 자주 쓴 순 → 최근 순 5개
 *  - 주간운동처럼 회차 표시가 붙는 제목은 하나로 묶음
 *  - 직접 입력했을 때만 보임 (편집으로 열었을 때는 안 뜸). ↑↓ 로 고르고 Enter, Esc 로 닫기, 클릭도 됨
 */
object TitleSuggestDesktop {
    data class Item(val title: String, val kind: Char, val count: Int, val last: Long, val category: String?)

    /** Main 에서 지정: (제목, 종류, 수정시각, 카테고리) 목록을 읽어 옴 */
    @Volatile var loader: (suspend () -> List<Pair<Pair<String, Char>, Pair<Long, String?>>>)? = null

    /** Main 에서 지정: 체크리스트 하위 항목 (이름, id) 목록 */
    @Volatile var itemLoader: (suspend () -> List<Pair<String, Long>>)? = null

    /** 하위 항목: 묶지 않고 같은 이름끼리만 셈 */
    suspend fun loadItems(): List<Item> = (runCatching { itemLoader?.invoke() }.getOrNull() ?: emptyList())
        .map { it.first.trim() to it.second }
        .filter { it.first.isNotBlank() && it.first != "TBD" }
        .groupBy { it.first }
        .map { (t, l) -> Item(t, '·', l.size, l.maxOf { it.second }, null) }

    fun normalize(t: String): String {
        val s = t.trim()
        if (com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(s)) return "주간운동"
        return s.replace(Regex("""\s*\(\d+주차\)$"""), "")
    }

    suspend fun load(): List<Item> = (runCatching { loader?.invoke() }.getOrNull() ?: emptyList())
        .filter { it.first.first.isNotBlank() }
        .groupBy { normalize(it.first.first) }
        .map { (t, list) ->
            val latest = list.maxBy { it.second.first }
            Item(t, latest.first.second, list.size, latest.second.first, latest.second.second)
        }

    fun filter(all: List<Item>, q: String): List<Item> {
        val k = q.trim()
        if (k.isEmpty()) return emptyList()
        return all.filter { it.title.contains(k, ignoreCase = true) && it.title != k }
            .sortedWith(compareByDescending<Item> { it.count }.thenByDescending { it.last })
            .take(5)
    }
}

class TitleSuggestState {
    var all by mutableStateOf<List<TitleSuggestDesktop.Item>>(emptyList())
    /** 사용자가 직접 입력했을 때만 목록을 보여 줌 */
    var edited by mutableStateOf(false)
    var hi by mutableStateOf(-1)
    /** 이미 들어 있어 후보에서 뺄 이름 */
    var exclude by mutableStateOf<Set<String>>(emptySet())
    fun items(q: String) = if (!edited) emptyList()
        else TitleSuggestDesktop.filter(if (exclude.isEmpty()) all else all.filter { it.title !in exclude }, q)
    /** 입력칸 onValueChange 에서 호출 */
    fun typed() { edited = true; hi = -1 }
    fun close() { edited = false; hi = -1 }
}

@Composable
fun rememberTitleSuggest(): TitleSuggestState {
    val st = remember { TitleSuggestState() }
    LaunchedEffect(Unit) { st.all = TitleSuggestDesktop.load() }
    return st
}

@Composable
fun rememberItemSuggest(): TitleSuggestState {
    val st = remember { TitleSuggestState() }
    LaunchedEffect(Unit) { st.all = TitleSuggestDesktop.loadItems() }
    return st
}

/** 제목 입력칸에 붙이는 키 처리: ↑↓ 이동, Enter 선택, Esc 닫기 */
fun Modifier.titleSuggestKeys(st: TitleSuggestState, q: String, onPick: (TitleSuggestDesktop.Item) -> Unit): Modifier =
    onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val its = st.items(q)
        if (its.isEmpty()) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> { st.hi = (st.hi + 1).coerceAtMost(its.lastIndex); true }
            Key.DirectionUp -> { st.hi = (st.hi - 1).coerceAtLeast(-1); true }
            Key.Enter, Key.NumPadEnter -> if (st.hi in its.indices) { onPick(its[st.hi]); st.close(); true } else false
            Key.Escape -> { st.close(); true }
            else -> false
        }
    }

/** 제목 입력칸 바로 아래에 두는 후보 목록 */
@Composable
fun TitleSuggestList(st: TitleSuggestState, q: String, onPick: (TitleSuggestDesktop.Item) -> Unit) {
    val its = st.items(q)
    if (its.isEmpty()) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
        .background(AppColors.surface)
        .border(1.dp, AppColors.border, RoundedCornerShape(6.dp))
        .padding(vertical = 2.dp)) {
        its.forEachIndexed { i, it ->
            Row(Modifier.fillMaxWidth()
                .background(if (i == st.hi) AppColors.primaryLight else androidx.compose.ui.graphics.Color.Transparent)
                .clickable { onPick(it); st.close() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${it.kind}", style = AppType.caption, color = AppColors.textSecondary,
                    modifier = Modifier.width(16.dp))
                Text(it.title, style = AppType.caption, color = AppColors.textPrimary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (it.count > 1) Text("×${it.count}", style = AppType.label, color = AppColors.textHint)
            }
        }
    }
}
