package com.done.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.done.app.model.*
import com.done.app.repository.CategoryRepository
import com.done.app.util.DateUtil
import com.done.app.viewmodel.*
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private fun idOfAny(a: Any): Long = when (a) {
    is TaskModel -> a.id
    is ChecklistModel -> a.id
    is com.done.app.model.DDayModel -> a.id
    else -> 0L
}

/** D-Day 와 일정을 구분된 섹션으로 추가 */
internal fun MutableList<ListItem>.addDDaySections(list: List<com.done.app.model.DDayModel>) {
    val dd = list.filter { !it.isEvent }; val ev = list.filter { it.isEvent }
    if (dd.isNotEmpty()) { add(ListItem.Section("D-Day")); dd.forEach { add(ListItem.DDay(it)) } }
    if (ev.isNotEmpty()) { add(ListItem.Section("일정")); ev.forEach { add(ListItem.DDay(it)) } }
}

sealed class ListItem {
    abstract val key: String
    data class Section(val label: String, val keyId: String = label,
        val collapseKey: String? = null, val collapsed: Boolean = false, val count: Int = 0) : ListItem() { override val key = "sec_$keyId" }
    data class Task(val task: TaskModel, val isTop: Boolean = false, val isTimedOverdue: Boolean = false) : ListItem() { override val key = "t_${task.id}" }
    data class ClHeader(val cl: ChecklistModel, val doneCount: Int, val totalCount: Int, val expanded: Boolean, val isTop: Boolean = false) : ListItem() { override val key = "cl_${cl.id}" }
    data class ClInfo(val cl: ChecklistModel) : ListItem() { override val key = "clinfo_${cl.id}" }
    data class ClSub(val item: ChecklistItemModel) : ListItem() { override val key = "ci_${item.id}_${item.isDone}" }
    data class ClAttachments(val cl: ChecklistModel) : ListItem() { override val key = "clattach_${cl.id}" }
    data class ClEditButton(val cl: ChecklistModel) : ListItem() { override val key = "cledit_${cl.id}" }
    data class ClAdd(val clId: Long) : ListItem() { override val key = "cladd_$clId" }
    data class DDay(val dday: com.done.app.model.DDayModel) : ListItem() { override val key = "dd_${dday.id}" }
    data class Memo(val memo: MemoModel) : ListItem() { override val key = "memo_${memo.id}" }
}

@Composable
fun HomeScreen(vm: HomeViewModel, categoryRepo: CategoryRepository,
               onNavigate: (NavScreen) -> Unit,
               syncManager: com.done.app.data.DesktopSyncManager? = null,
               attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
               desktopRepeatSettings: com.done.app.data.DesktopRepeatSettings? = null,
               ddayRepo: com.done.app.data.DesktopDDayRepository? = null) {
    val tasks       by vm.tasks.collectAsState()
    val checklists  by vm.checklists.collectAsState()
    val ddays       by vm.ddays.collectAsState()
    // 탭 필터 없는 전체 (미지정/카테고리 카운트용)
    val rawTasks     by vm.rawTasks.collectAsState()
    val rawChecklists by vm.rawChecklists.collectAsState()
    val rawDdays     by vm.rawDdays.collectAsState()
    val memos       by vm.memos.collectAsState()
    val sortOrder   by vm.sortOrder.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    var showSearchBar by remember { mutableStateOf(false) }
    val expandedId  by vm.expandedId.collectAsState()
    val expItems    by vm.expandedItems.collectAsState()
    val selected    by vm.selected.collectAsState()
    val categories  by vm.categories.collectAsState()
    val selectedCat by vm.selectedCategory.collectAsState()
    val filterDate  by vm.filterDate.collectAsState()
    val statsFilter by vm.statsFilter.collectAsState()
    val isTodayMenu by vm.isTodayMenu.collectAsState()
    val isMemoMenu  by vm.isMemoMenu.collectAsState()
    val isUnassigned by vm.isCategoryUnassigned.collectAsState()
    val itemCounts  by vm.itemCounts.collectAsState()
    val currentTab  by vm.currentTab.collectAsState()
    val attachmentTick by vm.attachmentTick.collectAsState()
    val scope = rememberCoroutineScope()

    // 메모 편집 상태
    var showMemoEditor  by remember { mutableStateOf(false) }
    var editingMemo     by remember { mutableStateOf<MemoModel?>(null) }
    var memoEditMode    by remember { mutableStateOf(false) }  // false=읽기, true=편집

    var showAddTask        by remember { mutableStateOf(false) }
    var editTask           by remember { mutableStateOf<TaskModel?>(null) }
    var showAddChecklist   by remember { mutableStateOf(false) }
    var editChecklist      by remember { mutableStateOf<ChecklistModel?>(null) }
    var editChecklistItems by remember { mutableStateOf<List<ChecklistItemModel>>(emptyList()) }
    var addItemForCl       by remember { mutableStateOf<Long?>(null) }
    var deleteConfirm      by remember { mutableStateOf(false) }
    // 선택 항목 카테고리 일괄 변경: 선택 창 + 결과 알림(실행 취소)
    var catPickerOpen      by remember { mutableStateOf(false) }
    var catResult          by remember { mutableStateOf<HomeViewModel.CatResult?>(null) }
    var catResultMsg       by remember { mutableStateOf("") }
    // 일괄 변경 창: 선택 항목(또는 빈 집합 = 정규식으로 찾기)
    var bulkOpen           by remember { mutableStateOf(false) }
    var bulkPre            by remember { mutableStateOf<Set<String>>(emptySet()) }
    val bulkNotice         by vm.bulkNotice.collectAsState()
    val lastBulk           by vm.lastBulk.collectAsState()
    var copyConfirm        by remember { mutableStateOf(false) }
    var detailTask         by remember { mutableStateOf<TaskModel?>(null) }
    var detailDDay         by remember { mutableStateOf<DDayModel?>(null) }
    var showAddDDay        by remember { mutableStateOf(false) }
    var showAddEvent       by remember { mutableStateOf(false) }
    var editDDay           by remember { mutableStateOf<DDayModel?>(null) }

    // Top 고정 - StateFlow에서 collect (동기화 시 즉시 반영)
    val topKeyFromFlow by (desktopRepeatSettings?.topKeyFlow
        ?: kotlinx.coroutines.flow.MutableStateFlow("")).collectAsState()
    var topKey by remember { mutableStateOf(topKeyFromFlow) }
    // topKeyFromFlow가 외부(동기화)에서 바뀌면 topKey에 반영
    LaunchedEffect(topKeyFromFlow) { topKey = topKeyFromFlow }
    var topConfirmNewKey by remember { mutableStateOf("") }
    var showTopConfirm   by remember { mutableStateOf(false) }
    fun taskTopKey(id: Long) = "task_$id"
    fun clTopKey(id: Long)   = "cl_$id"
    fun setTop(key: String) { topKey = key; desktopRepeatSettings?.setTopKey(key) }
    fun clearTop() { topKey = ""; desktopRepeatSettings?.clearTopKey() }
    fun handleTopToggle(newKey: String) {
        when {
            topKey == newKey -> clearTop()           // 이미 Top → 해제
            topKey.isNotBlank() -> { topConfirmNewKey = newKey; showTopConfirm = true }  // 대체 확인
            else -> setTop(newKey)                   // 새로 지정
        }
    }

    val listState = rememberLazyListState()

    // Top 지정/해제 시 최상단으로 스크롤
    LaunchedEffect(topKey) {
        listState.animateScrollToItem(0, scrollOffset = -8)
    }

    // 메뉴 선택(탭/필터/카테고리) 변경 시 목록 최상단으로 스크롤
    LaunchedEffect(filterDate, currentTab, selectedCat, isTodayMenu, isMemoMenu, isUnassigned, statsFilter) {
        listState.animateScrollToItem(0)
        // 오늘/전체/미완료/완료/카테고리/미지정 사이 이동은 검색 유지 (메모 메뉴는 메모 본문 검색이라 따로)
        if (isMemoMenu) { showSearchBar = false; vm.clearSearch() }
    }

    // Top 항목은 날짜범위(inViewRange) 필터만 우회, 탭(완료/미완료) 필터는 유지
    // tasks/checklists 는 이미 탭 필터 적용된 상태
    val filteredTasksBase = vm.filteredTasks(tasks)
    val filteredTasks = if (topKey.isNotBlank() && topKey.startsWith("task_")) {
        val topId = topKey.removePrefix("task_").toLongOrNull()
        // tasks(탭 필터 적용)에서 찾아야 완료/미완료 구분 유지
        val topTask = tasks.find { it.id == topId }
        if (topTask != null && filteredTasksBase.none { it.id == topId })
            filteredTasksBase + topTask else filteredTasksBase
    } else filteredTasksBase

    val filteredClsBase = vm.filteredChecklists(checklists)
    val filteredCls = if (topKey.isNotBlank() && topKey.startsWith("cl_")) {
        val topId = topKey.removePrefix("cl_").toLongOrNull()
        // checklists(탭 필터 적용)에서 찾아야 완료/미완료 구분 유지
        val topCl = checklists.find { it.id == topId }
        if (topCl != null && filteredClsBase.none { it.id == topId })
            filteredClsBase + topCl else filteredClsBase
    } else filteredClsBase

    val filteredDDays = vm.filteredDDays(ddays)
    val hideCompletedToday  by vm.hideCompleted.collectAsState()
    val hideCompletedGlobal by vm.hideCompleted.collectAsState()
    val hideCompleted       by vm.hideCompleted.collectAsState()

    // 검색 결과 (하위항목 포함 비동기 검색)
    var searchItems by remember { mutableStateOf<List<ListItem>?>(null) }
    // 오늘 메뉴 검색: 오늘/금주/차주/3주간 묶음은 유지하고 각 묶음 안에서 검색어에 맞는 항목만 남김
    // (체크리스트는 하위항목·하위항목 메모까지 봐야 해서 별도 계산)
    var todayMatchClIds by remember { mutableStateOf<Set<Long>?>(null) }
    // 오늘·카테고리·미지정 메뉴는 화면 구성을 유지한 채 그 안에서 검색 (scopedSearch)
    val scopedSearch = isTodayMenu || selectedCat != null || isUnassigned
    LaunchedEffect(searchQuery, scopedSearch, checklists) {
        todayMatchClIds = if (scopedSearch && searchQuery.isNotBlank()) vm.searchChecklistIds(searchQuery) else null
    }
    LaunchedEffect(searchQuery, tasks, checklists, ddays, expandedId, expItems, scopedSearch) {
        if (searchQuery.isBlank() || scopedSearch) { searchItems = null; return@LaunchedEffect }
        val q = searchQuery.lowercase()
        val result = mutableListOf<ListItem>()
        val matchDDs = ddays.filter { it.title.lowercase().contains(q) || it.note?.lowercase()?.contains(q) == true }
        // 하위항목 포함 체크리스트 검색 (suspend 호출)
        val matchClIds = vm.searchChecklistIds(searchQuery)
        val matchCls = checklists.filter { it.id in matchClIds }
        val matchTasks = tasks.filter { t ->
            t.title.lowercase().contains(q) || t.note?.lowercase()?.contains(q) == true
        }
        if (matchDDs.isEmpty() && matchCls.isEmpty() && matchTasks.isEmpty()) {
            result.add(ListItem.Section("검색 결과 없음"))
        } else {
            if (matchDDs.isNotEmpty()) { result.addDDaySections(matchDDs) }
            if (matchCls.isNotEmpty()) {
                result.add(ListItem.Section("체크리스트"))
                matchCls.forEach { cl ->
                    val counts = itemCounts[cl.id]; val done = counts?.first ?: 0; val total = counts?.second ?: 0
                    // expandedId 사용 → toggleExpand로 expand 가능
                    val expanded = expandedId == cl.id
                    result.add(ListItem.ClHeader(cl, done, total, expanded, isTop = false))
                    if (expanded) expItems.forEach { result.add(ListItem.ClSub(it)) }
                }
            }
            if (matchTasks.isNotEmpty()) { result.add(ListItem.Section("할 일")); matchTasks.forEach { result.add(ListItem.Task(it, isTop = false)) } }
        }
        searchItems = result
    }

    val items = when {
        isMemoMenu || isUnassigned -> {
            // 메모 메뉴 또는 미지정: 메모 목록 + task/cl/dday
            val filtMemos = vm.filteredMemos(if (isMemoMenu) searchQuery else "")
            if (isMemoMenu) {
                if (filtMemos.isEmpty()) listOf(ListItem.Section("메모 없음"))
                else filtMemos.map { ListItem.Memo(it) }
            } else {
                // 미지정: viewRange 적용 후 카테고리 없는 것만
                val rangedTasks = vm.filteredTasks(tasks)   // inViewRange 적용됨
                val rangedCls   = vm.filteredChecklists(checklists)
                // 미지정 메뉴 검색: 같은 구성 안에서 검색어에 맞는 항목만
                val uq = searchQuery.trim().lowercase()
                fun hit(title: String, note: String?) = uq.isEmpty() || title.lowercase().contains(uq) || note?.lowercase()?.contains(uq) == true
                val uTasks = rangedTasks.filter { it.category == null && (!hideCompletedGlobal || !it.isDone) && hit(it.title, it.note) }
                val uCls   = rangedCls.filter { it.category == null && (!hideCompletedGlobal || !it.isDone) &&
                    (uq.isEmpty() || todayMatchClIds?.contains(it.id) == true) }
                val uDDays = ddays.filter { it.category == null && (!hideCompletedGlobal || !it.isDone) && hit(it.title, it.note) }
                val uMemos = memos.filter { it.category == null && (uq.isEmpty() || it.body.lowercase().contains(uq)) }
                val result = mutableListOf<ListItem>()
                if (uDDays.isNotEmpty()) { result.addDDaySections(uDDays) }
                if (uCls.isNotEmpty()) result.add(ListItem.Section("체크리스트"))
                uCls.forEach { cl ->
                    val counts = itemCounts[cl.id]; val done = counts?.first ?: 0; val total = counts?.second ?: 0
                    result.add(ListItem.ClHeader(cl, done, total, expandedId == cl.id))
                    if (expandedId == cl.id) {
                        result.add(ListItem.ClInfo(cl))
                        expItems.forEach { result.add(ListItem.ClSub(it)) }
                        result.add(ListItem.ClEditButton(cl))
                        result.add(ListItem.ClAttachments(cl))
                    }
                }
                if (uTasks.isNotEmpty()) { result.add(ListItem.Section("할 일")); uTasks.forEach { result.add(ListItem.Task(it)) } }
                if (uMemos.isNotEmpty()) { result.add(ListItem.Section("메모")); uMemos.forEach { result.add(ListItem.Memo(it)) } }
                if (result.isEmpty()) result.add(ListItem.Section(if (uq.isEmpty()) "미지정 항목 없음" else "검색 결과 없음"))
                result
            }
        }
        searchQuery.isNotBlank() && !scopedSearch ->
            searchItems ?: listOf(ListItem.Section("검색 중…"))
        else -> {
            // 오늘 메뉴에서 검색 중이면 입력 목록을 먼저 걸러서 묶음 구성
            val tq = if (scopedSearch) searchQuery.trim().lowercase() else ""
            val srcTasks = if (tq.isEmpty()) filteredTasks
                else filteredTasks.filter { it.title.lowercase().contains(tq) || it.note?.lowercase()?.contains(tq) == true }
            val srcCls = if (tq.isEmpty()) filteredCls
                else todayMatchClIds?.let { ids -> filteredCls.filter { it.id in ids } } ?: emptyList()
            val srcDDays = if (tq.isEmpty()) filteredDDays
                else filteredDDays.filter { it.title.lowercase().contains(tq) || it.note?.lowercase()?.contains(tq) == true }
            val base = buildListItems(srcTasks, srcCls, sortOrder, expandedId, expItems,
                vm = vm, isTodayMenu = isTodayMenu, itemCounts = itemCounts, ddays = srcDDays,
                topKey = topKey, hideCompletedToday = hideCompleted,
                // 완료탭·캘린더 필터에서는 완료숨김 비적용
                hideCompletedGlobal = if (currentTab == HomeTab.DONE || statsFilter != null || (filterDate != null && !isTodayMenu)) false else hideCompleted)
            if (selectedCat != null) {
                val catMemos = memos.filter { it.category == selectedCat && (tq.isEmpty() || it.body.lowercase().contains(tq)) }
                if (catMemos.isNotEmpty()) {
                    base + listOf(ListItem.Section("메모")) + catMemos.map { ListItem.Memo(it) }
                } else base
            } else base
        }
    }

    // items의 첫 항목이 Top인 경우 최상단으로 스크롤 (최초 실행 포함)
    val firstItemIsTop = items.isNotEmpty() && (
        (items[0] is ListItem.Task && (items[0] as ListItem.Task).isTop) ||
        (items[0] is ListItem.ClHeader && (items[0] as ListItem.ClHeader).isTop)
    )
    LaunchedEffect(firstItemIsTop) {
        if (firstItemIsTop) listState.animateScrollToItem(0, scrollOffset = -8)
    }

    // 헤더에 표시할 제목 계산
    // 상단 타이틀 계산
    val headerTitle = when {
        statsFilter != null          -> "통계 목록"
        isMemoMenu                   -> "메모"
        isUnassigned                 -> "미지정"
        isTodayMenu -> {
            val today = LocalDate.now()
            val dow = DateUtil.koDow(today)
            "Today  ${today.monthValue}월 ${today.dayOfMonth}일 ($dow)"
        }
        filterDate != null -> filterDate!!.let {
            runCatching {
                val d = LocalDate.parse(it, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                "${d.monthValue}월 ${d.dayOfMonth}일(${DateUtil.koDow(d)})"
            }.getOrDefault(it)
        }
        selectedCat != null          -> selectedCat!!
        currentTab == HomeTab.DONE   -> "완료"
        currentTab == HomeTab.UNDONE -> "미완료"
        else                         -> "전체"
    }
    val countResult = remember(tasks, checklists, ddays, rawDdays, memos, isTodayMenu, selectedCat, filterDate, isMemoMenu, isUnassigned, currentTab, searchQuery, statsFilter) {
        when {
            // 메모 메뉴 (탭 조건보다 먼저)
            isMemoMenu -> {
                val cnt = vm.filteredMemos(searchQuery).size
                if (cnt > 0) "$cnt" else ""
            }
            // 미지정 메뉴: filteredTasks로 viewRange 반영
            isUnassigned -> {
                val t = vm.filteredTasks(tasks).filter { it.category == null }
                val c = vm.filteredChecklists(checklists).filter { it.category == null }
                val d = rawDdays.filter { it.category == null }
                val m = memos.filter { it.category == null }
                val total = t.size + c.size + d.size
                val done  = t.count { it.isDone } + c.count { it.isDone } + d.count { it.isDone }
                val mCnt  = m.size
                when {
                    total > 0 && mCnt > 0 -> "$done/$total ($mCnt)"
                    total > 0             -> "$done/$total"
                    mCnt > 0              -> "메모 $mCnt"
                    else                  -> ""
                }
            }
            // 완료 메뉴
            currentTab == HomeTab.DONE -> {
                val cnt = vm.filteredTasks(tasks).size + vm.filteredChecklists(checklists).size + vm.filteredDDays(ddays).size
                if (cnt > 0) "$cnt" else ""
            }
            // 미완료 메뉴
            currentTab == HomeTab.UNDONE -> {
                val cnt = vm.filteredTasks(tasks).size + vm.filteredChecklists(checklists).size + vm.filteredDDays(ddays).size
                if (cnt > 0) "$cnt" else ""
            }
            // 오늘 메뉴
            isTodayMenu -> {
                val (done, total) = vm.todayMenuCount(tasks, checklists, ddays)
                if (total > 0) "$done/$total" else ""
            }
            // 카테고리별 메뉴: filteredTasks로 viewRange 반영
            selectedCat != null -> {
                val t = vm.filteredTasks(tasks).filter { it.category == selectedCat }
                val c = vm.filteredChecklists(checklists).filter { it.category == selectedCat }
                val d = rawDdays.filter { it.category == selectedCat }
                val m = memos.filter { it.category == selectedCat }
                val total = t.size + c.size + d.size
                val done  = t.count { it.isDone } + c.count { it.isDone } + d.count { it.isDone }
                val mCnt  = m.size
                when {
                    total > 0 && mCnt > 0 -> "$done/$total ($mCnt)"
                    total > 0             -> "$done/$total"
                    mCnt > 0              -> "메모 $mCnt"
                    else                  -> ""
                }
            }
            // 전체 메뉴
            else -> {
                val t = vm.filteredTasks(tasks)
                val c = vm.filteredChecklists(checklists)
                val d = vm.filteredDDays(ddays)
                val total = t.size + c.size + d.size
                val done  = t.count { it.isDone } + c.count { it.isDone } + d.count { it.isDone }
                if (total > 0) "$done/$total" else ""
            }
        }
    }

    val showTaskPanel = showAddTask || editTask != null

    // 패널 너비 (드래그로 조절, 280~700dp)
    var panelWidth by remember { mutableStateOf(340.dp) }
    val minPanelWidth = 280.dp
    val maxPanelWidth = 700.dp
    val defaultPanelWidth = 340.dp
    // panelWidth에서 직접 파생 - 별도 State 불필요
    val isPanelExpanded = panelWidth >= maxPanelWidth

    fun togglePanelExpand() {
        panelWidth = if (isPanelExpanded) defaultPanelWidth else maxPanelWidth
    }

    // Box 오버레이: 목록은 항상 전체 크기, 패널이 우측에서 덮는 방식
    Box(Modifier.fillMaxSize()) {
    // ── 목록 영역 (항상 전체 크기 유지)
    Column(Modifier.fillMaxSize().background(AppColors.bg)) {

        // ── 통계 목록 필터 배너 (해제하면 통계 화면으로 복귀)
        statsFilter?.let { sf ->
            Row(modifier = Modifier.fillMaxWidth()
                .background(AppColors.primaryLight)
                .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.BarChart, null, modifier = Modifier.size(12.dp), tint = AppColors.primary)
                Spacer(Modifier.width(6.dp))
                Text("통계 · ${sf.label} 목록만 표시 중", style = AppType.caption, color = AppColors.primary,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    vm.clearStatsFilter()
                    onNavigate(NavScreen.STATS)
                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("해제", style = AppType.caption, color = AppColors.primary)
                }
            }
        }

        // ── 날짜 필터 배너 (오늘 메뉴는 2섹션으로 표시하므로 배너 숨김)
        if (filterDate != null && !isTodayMenu) {
            Row(modifier = Modifier.fillMaxWidth()
                .background(AppColors.primaryLight)
                .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CalendarMonth, null, modifier = Modifier.size(12.dp), tint = AppColors.primary)
                Spacer(Modifier.width(6.dp))
                Text("$headerTitle 마감일 필터 중", style = AppType.caption, color = AppColors.primary,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    vm.clearFilterDate()
                    onNavigate(NavScreen.CALENDAR)
                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("해제", style = AppType.caption, color = AppColors.primary)
                }
            }
        }

        // ── 페이지 헤더 (스크린샷: TODAY SUN 10 MAY  + 숫자)
        Row(modifier = Modifier.fillMaxWidth()
            .padding(start = 24.dp, end = 20.dp, top = 24.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Bottom) {
            Text(headerTitle, style = AppType.heading)
            // 오늘 메뉴: 구글 캘린더 일정 가져오기 (오늘 ~ 이후 3주간 범위)
            if (isTodayMenu && ddayRepo != null) {
                Spacer(Modifier.width(6.dp))
                GcalImportButton(ddayRepo, syncManager)
            }
            Spacer(Modifier.weight(1f))
            if (countResult.isNotEmpty()) {
                Text(countResult, style = AppType.heading.copy(
                    color = AppColors.textHint, fontSize = 13.sp))
            }
        }

        // ── 카테고리 일괄 변경 결과 (6초 뒤 사라짐, 실행 취소 가능)
        catResult?.let { r ->
            LaunchedEffect(r) { kotlinx.coroutines.delay(6000); if (catResult === r) catResult = null }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp)).background(AppColors.primaryLight)
                .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(catResultMsg, style = AppType.caption, color = AppColors.textPrimary, modifier = Modifier.weight(1f))
                if (r.changes.isNotEmpty()) TextButton(onClick = {
                    scope.launch { vm.undoCategory(r.changes); syncManager?.notifyChanged() }
                    catResult = null
                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("실행 취소", style = AppType.caption, color = AppColors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }

        // ── 일괄 변경 결과: 다른 화면에 다녀와도 남아 있음. 취소(되돌리기) 또는 적용(확정)을 누르면 닫힘
        val bulkU = lastBulk
        if (bulkU != null && bulkNotice != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp)).background(AppColors.primaryLight)
                .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(bulkNotice ?: "", style = AppType.caption, color = AppColors.textPrimary, modifier = Modifier.weight(1f))
                if (!bulkU.isEmpty) TextButton(onClick = {
                    scope.launch { vm.bulkUndo(bulkU); syncManager?.notifyChanged() }
                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("취소", style = AppType.caption, color = AppColors.textSecondary, fontWeight = FontWeight.Medium)
                }
                // 적용: 바뀐 내용 확정, 안내 줄만 닫음 (일괄 변경 창의 "마지막 변경 되돌리기"는 다음 일괄 변경 전까지 유지)
                TextButton(onClick = { vm.dismissBulkNotice() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("적용", style = AppType.caption, color = AppColors.primary, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // ── 선택 모드 툴바
        if (selected.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .background(AppColors.surfaceElevated, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size}개 선택", style = AppType.caption,
                    color = AppColors.primary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { copyConfirm = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("복사", style = AppType.caption, color = AppColors.accent, fontWeight = FontWeight.Medium)
                }
                if (selected.size == 1) {
                    val selKey = selected.first()
                    // Lock 버튼 상태 확인
                    val isLockedSel = when {
                        selKey.startsWith("T:")    -> filteredTasks.find { it.id == selKey.removePrefix("T:").toLongOrNull() }?.isLocked == true
                        selKey.startsWith("C:")    -> filteredCls.find   { it.id == selKey.removePrefix("C:").toLongOrNull() }?.isLocked == true
                        selKey.startsWith("dday:") -> filteredDDays.find { it.id == selKey.removePrefix("dday:").toLongOrNull() }?.isLocked == true
                        selKey.startsWith("M:")    -> memos.find          { it.id == selKey.removePrefix("M:").toLongOrNull() }?.isLocked == true
                        else -> false
                    }
                    // 편집 (잠긴 항목은 비활성)
                    TextButton(onClick = {
                        if (!isLockedSel) when {
                            selKey.startsWith("T:") -> {
                                editTask = filteredTasks.find { it.id == selKey.removePrefix("T:").toLongOrNull() }
                                vm.clearSelection()
                            }
                            selKey.startsWith("dday:") -> {
                                editDDay = filteredDDays.find { it.id == selKey.removePrefix("dday:").toLongOrNull() }
                                vm.clearSelection()
                            }
                            selKey.startsWith("M:") -> {
                                val id = selKey.removePrefix("M:").toLongOrNull()
                                editingMemo = memos.find { it.id == id }
                                memoEditMode = true; showMemoEditor = true
                                vm.clearSelection()
                            }
                            else -> {
                                val id = selKey.removePrefix("C:").toLongOrNull()
                                val cl = filteredCls.find { it.id == id }
                                scope.launch {
                                    editChecklistItems = if (cl != null) vm.getChecklistItems(cl.id) else emptyList()
                                    editChecklist = cl
                                }
                                vm.clearSelection()
                            }
                        }
                    }, contentPadding = PaddingValues(horizontal = 8.dp),
                       enabled = !isLockedSel) {
                        Text("편집", style = AppType.caption,
                            color = if (isLockedSel) AppColors.textHint else AppColors.primary,
                            fontWeight = FontWeight.Medium)
                    }
                    // Lock 버튼
                    TextButton(onClick = {
                        scope.launch {
                            when {
                                selKey.startsWith("T:") -> filteredTasks.find { it.id == selKey.removePrefix("T:").toLongOrNull() }?.let { vm.toggleLockTask(it).join() }
                                selKey.startsWith("C:") -> filteredCls.find   { it.id == selKey.removePrefix("C:").toLongOrNull() }?.let { vm.toggleLockChecklist(it).join() }
                                selKey.startsWith("dday:") -> filteredDDays.find { it.id == selKey.removePrefix("dday:").toLongOrNull() }?.let { vm.toggleLockDDay(it).join() }
                                selKey.startsWith("M:") -> memos.find          { it.id == selKey.removePrefix("M:").toLongOrNull() }?.let { vm.toggleLockMemo(it).join() }
                            }
                            syncManager?.notifyChanged()
                        }
                        vm.clearSelection()
                    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(
                            if (isLockedSel) "🔓잠금해제" else "🔒잠금",
                            style = AppType.caption, color = AppColors.textSecondary, fontWeight = FontWeight.Medium
                        )
                    }
                    // Top 버튼
                    if (selKey.startsWith("T:") || selKey.startsWith("C:")) {
                        val selTopKey = if (selKey.startsWith("T:"))
                            selKey.removePrefix("T:").toLongOrNull()?.let { taskTopKey(it) } ?: ""
                        else
                            selKey.removePrefix("C:").toLongOrNull()?.let { clTopKey(it) } ?: ""
                        val isSelTop = selTopKey.isNotBlank() && topKey == selTopKey
                        TextButton(onClick = {
                            if (selTopKey.isNotBlank()) handleTopToggle(selTopKey)
                            vm.clearSelection()
                        }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(
                                if (isSelTop) "Top해제" else "Top",
                                style = AppType.caption,
                                color = if (isSelTop) AppColors.textHint else AppColors.accent,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
                // 선택된 항목 중 하나라도 잠긴 것이 있으면 삭제 비활성
                val hasLockedInSelection = selected.any { key ->
                    when {
                        key.startsWith("T:")    -> filteredTasks.find { it.id == key.removePrefix("T:").toLongOrNull() }?.isLocked == true
                        key.startsWith("C:")    -> filteredCls.find   { it.id == key.removePrefix("C:").toLongOrNull() }?.isLocked == true
                        key.startsWith("dday:") -> filteredDDays.find { it.id == key.removePrefix("dday:").toLongOrNull() }?.isLocked == true
                        key.startsWith("M:")    -> memos.find          { it.id == key.removePrefix("M:").toLongOrNull() }?.isLocked == true
                        else -> false
                    }
                }
                // 카테고리 일괄 변경 (잠긴 항목은 건너뜀, 반복은 묶음 전체)
                TextButton(onClick = { catPickerOpen = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("카테고리", style = AppType.caption, color = AppColors.primary, fontWeight = FontWeight.Medium)
                }
                // 일괄 변경 (날짜·시간·완료 등). 메모는 제외
                TextButton(onClick = { bulkPre = selected.filter { !it.startsWith("M:") }.toSet(); bulkOpen = true },
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("일괄 변경", style = AppType.caption, color = AppColors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(
                    onClick = { if (!hasLockedInSelection) deleteConfirm = true },
                    enabled = !hasLockedInSelection,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("삭제", style = AppType.caption,
                        color = if (hasLockedInSelection) AppColors.danger.copy(alpha = 0.3f) else AppColors.danger,
                        fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { vm.clearSelection() }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("취소", style = AppType.caption, color = AppColors.textHint)
                }
            }
        } else {
            // ── 일반 툴바 (완료숨김 + 정렬 + 추가 버튼)
            Row(modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                // 완료숨김 토글 (캘린더 필터 중에는 숨김)
                val isCalendarFilter = filterDate != null && !isTodayMenu
                val showHideBtn = statsFilter == null && !isCalendarFilter && (isTodayMenu ||
                    (!isMemoMenu &&
                     currentTab == HomeTab.ALL &&
                     filterDate == null))
                if (showHideBtn) {
                    val isChecked = hideCompleted
                    val onToggle  = vm::toggleHideCompleted
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(width = 34.dp, height = 20.dp),
                            contentAlignment = Alignment.Center) {
                            androidx.compose.material3.Switch(
                                checked = isChecked,
                                onCheckedChange = {
                                    onToggle()
                                    if (!isTodayMenu) {
                                        vm.setSortOrder(
                                            if (!isChecked) SortOrder.BY_TYPE_ASC else SortOrder.BY_TYPE
                                        )
                                    }
                                },
                                modifier = Modifier.scale(0.65f),
                                colors = androidx.compose.material3.SwitchDefaults.colors(
                                    checkedThumbColor = AppColors.accent,
                                    checkedTrackColor = AppColors.accent.copy(alpha = 0.5f),
                                    uncheckedThumbColor = AppColors.textSecondary,
                                    uncheckedTrackColor = AppColors.textHint.copy(alpha = 0.4f),
                                    uncheckedBorderColor = AppColors.textSecondary
                                )
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("완료숨김", style = AppType.caption, color = AppColors.textHint,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                val sortLabel = when (sortOrder) {
                    SortOrder.BY_TYPE       -> "유형+마감↓"
                    SortOrder.BY_TYPE_ASC   -> "유형+마감↑"
                    SortOrder.DESC          -> "마감↓"
                    SortOrder.ASC           -> "마감↑"
                    SortOrder.BY_START_DATE -> "시작↑"
                    SortOrder.BY_DONE_DATE  -> if (isMemoMenu) "수정일↓" else "완료↓"
                    SortOrder.BY_CATEGORY   -> "카테고리"
                    SortOrder.BY_TITLE      -> "제목"
                }
                IconTextButton(sortLabel, onClick = { vm.toggleSort() })
                Spacer(Modifier.width(6.dp))
                // 검색: 캘린더필터/미지정에서 숨김, 오늘(묶음 안에서 검색)·메모는 표시
                val showSearch = !isCalendarFilter
                if (showSearch) {
                    IconButton(onClick = { showSearchBar = !showSearchBar; if (!showSearchBar) vm.clearSearch() },
                        modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Search, "검색", tint = AppColors.textHint, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                }
                if (!isMemoMenu) {
                    IconTextButton("체크리스트", Icons.Default.Checklist, onClick = { showAddChecklist = true })
                    Spacer(Modifier.width(6.dp))
                    IconTextButton("D-Day", Icons.Default.Event, onClick = { showAddDDay = true })
                    Spacer(Modifier.width(6.dp))
                    IconTextButton("일정", Icons.Default.DateRange, onClick = { showAddEvent = true })
                    Spacer(Modifier.width(6.dp))
                }
                // 메모 추가 버튼 (메모 메뉴에서는 기본, 다른 메뉴에서도 표시)
                Box(modifier = Modifier
                    .background(if (isMemoMenu) AppColors.primary else AppColors.surfaceElevated, RoundedCornerShape(8.dp))
                    .clickable {
                        editingMemo = null; memoEditMode = true; showMemoEditor = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Edit, null, modifier = Modifier.size(11.dp),
                            tint = if (isMemoMenu) Color.White else AppColors.textSecondary)
                        Spacer(Modifier.width(4.dp))
                        Text("메모", style = AppType.caption,
                            color = if (isMemoMenu) Color.White else AppColors.textSecondary,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
                if (!isMemoMenu) {
                    Spacer(Modifier.width(6.dp))
                    Box(modifier = Modifier
                        .background(AppColors.primary, RoundedCornerShape(8.dp))
                        .clickable { showAddTask = true }
                        .padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(13.dp), tint = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text("할 일", style = AppType.caption, color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // ── 검색바
        if (showSearchBar) {
            // 검색바가 열리면 입력칸에 바로 커서가 가도록 포커스
            val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(50)
                runCatching { searchFocus.requestFocus() }
            }
            Row(modifier = Modifier.fillMaxWidth()
                .background(AppColors.surfaceElevated)
                .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = AppColors.textHint, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = searchQuery,
                    onValueChange = { vm.setSearchQuery(it) },
                    modifier = Modifier.weight(1f).focusRequester(searchFocus)
                        // ESC: 검색바 닫고 검색어 지움
                        .onPreviewKeyEvent { e ->
                            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                e.key == androidx.compose.ui.input.key.Key.Escape) {
                                showSearchBar = false; vm.clearSearch(); true
                            } else false
                        },
                    singleLine = true,
                    // 깜빡이는 커서 색 (기본값은 검정이라 어두운 테마에서 안 보였음)
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.primary),
                    textStyle = AppType.body.copy(color = AppColors.textPrimary),
                    decorationBox = { inner ->
                        if (searchQuery.isEmpty()) Text("제목, 메모, 하위항목 검색…", style = AppType.body, color = AppColors.textHint)
                        inner()
                    }
                )
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { vm.clearSearch() }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Default.Close, null, tint = AppColors.textHint, modifier = Modifier.size(14.dp))
                    }
                }
                // 정규식으로 찾아 일괄 변경 (검색어를 정규식 칸에 그대로 넘김)
                TextButton(onClick = { bulkPre = emptySet(); bulkOpen = true },
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("일괄 변경", style = AppType.caption, color = AppColors.primary)
                }
            }
            HorizontalDivider(color = AppColors.border)
        }

        // ── 목록
        Box(modifier = Modifier.weight(1f)) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
            items(items, key = { it.key }) { item ->
                when (item) {
                    is ListItem.Section      -> SectionHeaderRow(item.label, item.collapseKey, item.collapsed, item.count)
                    is ListItem.Task         -> TaskRow(
                        task = item.task,
                        isSelected = vm.isTaskSelected(item.task.id),
                        categories = categories,
                        forceOverdue = item.isTimedOverdue,
                        onCheck    = { scope.launch { vm.toggleTask(item.task); syncManager?.notifyChanged() } },
                        onClick    = {
                            if (vm.hasSelection()) vm.toggleSelectTask(item.task.id)
                            else {
                                detailDDay = null; showAddDDay = false; showAddEvent = false; editDDay = null
                                showAddChecklist = false; editChecklist = null
                                showAddTask = false; editTask = null
                                showMemoEditor = false
                                detailTask = item.task
                            }
                        },
                        onLongClick = { vm.toggleSelectTask(item.task.id) },
                        onEdit     = { if (!item.task.isLocked) editTask = item.task },
                        onDelete   = { if (!item.task.isLocked) scope.launch {
                            attachmentRepo?.deleteByOwner("task", item.task.id, syncManager?.dropbox)
                            vm.deleteTask(item.task); scope.launch { syncManager?.notifyChanged() }
                        }},
                        onLock     = { scope.launch { vm.toggleLockTask(item.task).join(); syncManager?.notifyChanged() } },
                        isTop = item.isTop,
                        onTop = { handleTopToggle(taskTopKey(item.task.id)) },
                        attachmentRepo = attachmentRepo,
                        attachmentTick = attachmentTick
                    )
                    is ListItem.ClHeader     -> ChecklistHeaderRow(
                        cl = item.cl, doneCount = item.doneCount,
                        totalCount = item.totalCount, expanded = item.expanded,
                        isSelected = vm.isClSelected(item.cl.id),
                        categories = categories,
                        onCheck    = { scope.launch { vm.toggleChecklist(item.cl).join(); syncManager?.notifyChanged() } },
                        onClick    = { if (vm.hasSelection()) vm.toggleSelectCl(item.cl.id) else vm.toggleExpand(item.cl.id) },
                        onLongClick = { vm.toggleSelectCl(item.cl.id) },
                        onEdit     = {
                            if (!item.cl.isLocked) scope.launch {
                                editChecklistItems = vm.getChecklistItems(item.cl.id)
                                editChecklist = item.cl
                            }
                        },
                        onDelete   = { if (!item.cl.isLocked) scope.launch {
                            attachmentRepo?.deleteByOwner("checklist", item.cl.id, syncManager?.dropbox)
                            vm.deleteChecklist(item.cl); scope.launch { syncManager?.notifyChanged() }
                        }},
                        isTop = item.isTop,
                        onTop = { handleTopToggle(clTopKey(item.cl.id)) },
                        attachmentRepo = attachmentRepo,
                        attachmentTick = attachmentTick
                    )
                    is ListItem.ClSub        -> ChecklistSubRow(
                        item    = item.item,
                        onCheck  = { vm.toggleChecklistItem(item.item); syncManager?.notifyChanged() },
                        onDelete = { vm.deleteChecklistItem(item.item); scope.launch { syncManager?.notifyChanged() } },
                        onMemoSave = { it, memo -> vm.updateItemMemo(it, memo); scope.launch { syncManager?.notifyChanged() } },
                        exerciseMemo = com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(checklists.find { it.id == item.item.checklistId }?.title),
                        exerciseWeekDate = checklists.find { it.id == item.item.checklistId }?.let { it.startDate ?: it.dueDate },
                        onExerciseSave = { it, memo -> vm.saveExerciseMemo(it, memo); scope.launch { syncManager?.notifyChanged() } }
                    )
                    is ListItem.ClInfo       -> ChecklistInfoRow(cl = item.cl)
                    is ListItem.ClEditButton -> ChecklistEditButtonRow(onClick = {
                        if (!item.cl.isLocked) scope.launch {
                            editChecklistItems = vm.getChecklistItems(item.cl.id)
                            editChecklist = item.cl
                        }
                    })
                    is ListItem.ClAdd        -> ChecklistAddRow(onClick = { addItemForCl = item.clId })
                    is ListItem.ClAttachments -> {
                        if (attachmentRepo != null) {
                            Box(modifier = Modifier.padding(start = 28.dp, end = 4.dp, bottom = 6.dp)) {
                                AttachmentReadOnlySection(
                                    ownerType = "checklist",
                                    ownerId = item.cl.id,
                                    attachmentRepo = attachmentRepo,
                                    dropbox = syncManager?.dropbox,
                                    showImageGallery = false
                                )
                            }
                        }
                    }
                    is ListItem.DDay         -> DDayRow(
                        dday = item.dday,
                        isSelected = selected.contains(vm.ddayKey(item.dday.id)),
                        categories = categories,
                        onClick = {
                            if (vm.hasSelection()) vm.toggleSelectDDay(item.dday.id)
                            else {
                                // 기존 열린 패널/상세 모두 닫고 D-Day 상세 열기
                                detailTask = null; showAddTask = false; editTask = null
                                showAddChecklist = false; editChecklist = null
                                showAddDDay = false; showAddEvent = false; editDDay = null
                                showMemoEditor = false
                                detailDDay = item.dday
                            }
                        },
                        onLongClick = { vm.toggleSelectDDay(item.dday.id) },
                        onEdit = {
                            if (!item.dday.isLocked) {
                                detailTask = null; detailDDay = null
                                editDDay = item.dday
                            }
                        }
                    )
                    is ListItem.Memo -> MemoRow(
                        memo = item.memo,
                        isSelected = selected.contains(vm.memoKey(item.memo.id)),
                        attachmentRepo = attachmentRepo,
                        attachmentTick = attachmentTick,
                        onClick = {
                            if (vm.hasSelection()) vm.toggleSelectMemo(item.memo.id)
                            else { editingMemo = item.memo; memoEditMode = false; showMemoEditor = true }  // 읽기 모드로만 열림
                        },
                        onLongClick = { vm.toggleSelectMemo(item.memo.id) }
                    )
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
        val showScrollbar = listState.canScrollForward || listState.canScrollBackward
        if (showScrollbar) {
            VerticalScrollbar(
                adapter = rememberScrollbarAdapter(listState),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                style = defaultScrollbarStyle().copy(
                    unhoverColor = AppColors.scrollbarThumb.copy(alpha = 0.5f),
                    hoverColor   = AppColors.scrollbarThumb
                )
            )
        }
        } // Box

        // ── 롱클릭 메뉴 다이얼로그

        // ── D-Day 상세 패널
    detailDDay?.let { dd ->
        DDayDetailPanel(
            dday = dd,
            onDismiss = { detailDDay = null },
            onEdit = { if (!dd.isLocked) { editDDay = dd; detailDDay = null } }
        )
    }

    // ── 할일 상세 패널
        // 바텀시트: tasks Flow에서 최신 task 찾아서 렌더 (체크 상태 즉시 반영)
        detailTask?.let { dt ->
            val task = tasks.find { it.id == dt.id } ?: dt
            TaskDetailPanel(task = task, categories = categories,
                attachmentRepo = attachmentRepo,
                syncManager = syncManager,
                onDismiss = { detailTask = null },
                onToggleDone = { scope.launch { vm.toggleTask(task); syncManager?.notifyChanged() } },
                onEdit = { if (!task.isLocked) { editTask = task; detailTask = null } })
        }

    // 메모 → MemoPanel로 대체 (상단 Box 레이아웃 참조)
    }  // Column (목록) 닫기

    // ── 패널 오버레이 (목록 우측에 덮는 방식, Alignment.CenterEnd)
    val showChecklistPanel = showAddChecklist || editChecklist != null
    val showDDayPanel      = showAddDDay || showAddEvent || editDDay != null
    val showMemoPanel      = showMemoEditor
    val anyPanelOpen       = showTaskPanel || showChecklistPanel || showDDayPanel || showMemoPanel

    // 패널이 열리거나 닫힐 때 포커스를 먼저 해제 → 닫히는 패널 안 입력칸에 포커스가 남아
    // 사라진 화면 요소로 이벤트가 가는 오류('unattached node') 방지
    val panelFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(showTaskPanel, showChecklistPanel, showDDayPanel, showMemoPanel) {
        runCatching { panelFocusManager.clearFocus(force = true) }
    }

    // 패널 충돌 해결: 체크리스트/D-Day/메모 패널이 열리면 할일 패널 닫기
    LaunchedEffect(showChecklistPanel, showDDayPanel, showMemoPanel) {
        if (showChecklistPanel || showDDayPanel || showMemoPanel) {
            showAddTask = false; editTask = null
        }
    }
    LaunchedEffect(showTaskPanel) {
        if (showTaskPanel) {
            showAddChecklist = false; editChecklist = null; editChecklistItems = emptyList()
            showAddDDay = false; showAddEvent = false; editDDay = null
            showMemoEditor = false; editingMemo = null
        }
    }
    LaunchedEffect(showChecklistPanel) {
        if (showChecklistPanel) {
            showAddTask = false; editTask = null
            showAddDDay = false; showAddEvent = false; editDDay = null
            showMemoEditor = false; editingMemo = null
        }
    }
    LaunchedEffect(showDDayPanel) {
        if (showDDayPanel) {
            showAddTask = false; editTask = null
            showAddChecklist = false; editChecklist = null; editChecklistItems = emptyList()
            showMemoEditor = false; editingMemo = null
        }
    }
    LaunchedEffect(showMemoPanel) {
        if (showMemoPanel) {
            showAddTask = false; editTask = null
            showAddChecklist = false; editChecklist = null; editChecklistItems = emptyList()
            showAddDDay = false; showAddEvent = false; editDDay = null
        }
    }

    // ── 우측: 할일 패널
    AnimatedVisibility(visible = showTaskPanel,
        enter = slideInHorizontally(initialOffsetX = {it}),
        exit  = slideOutHorizontally(targetOffsetX = {it}),
        modifier = Modifier.align(Alignment.CenterEnd)) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        Row(Modifier.fillMaxHeight()) {
            Box(modifier = Modifier
                .fillMaxHeight().width(4.dp).background(AppColors.border)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val drag = event.changes.firstOrNull() ?: break
                                if (drag.positionChange() != androidx.compose.ui.geometry.Offset.Zero) {
                                    val deltaX = drag.positionChange().x
                                    val deltaDp = with(density) { deltaX.toDp() }
                                    panelWidth = (panelWidth - deltaDp).coerceIn(minPanelWidth, maxPanelWidth)
                                    drag.consume()
                                }
                            } while (drag.pressed)
                        }
                    }
                }
                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon(
                    java.awt.Cursor(java.awt.Cursor.W_RESIZE_CURSOR)))
            )
            TaskPanel(task = editTask, categories = categories,
                panelWidth = panelWidth,
                isExpanded = isPanelExpanded,
                onToggleExpand = { togglePanelExpand() },
                attachmentRepo = attachmentRepo,
                maxAttachmentBytes = desktopRepeatSettings?.getMaxAttachmentBytes() ?: MAX_ATTACHMENT_BYTES,
                dropbox = syncManager?.dropbox,
                onAttachmentChanged = { vm.notifyAttachmentChanged() },
                onDismiss = { showAddTask = false; editTask = null },
                onSave = { t, _, detachOnly -> vm.saveTask(t, detachOnly); showAddTask = false; editTask = null; scope.launch { syncManager?.notifyChanged() } },
                onSaveKeepOpen = { t, detachOnly ->
                    val job = vm.saveTask(t, detachOnly)
                    scope.launch { job.join(); syncManager?.notifyChanged() }
                    job
                },
                onEventLinked = { id, eid -> vm.linkGoogleEvent(id, eid).invokeOnCompletion { scope.launch { syncManager?.notifyChanged() } } },
                onDelete = { t, whole -> if (!t.isLocked) {
                    scope.launch {
                        val targets = if (whole) vm.taskGroupMembers(t) else listOf(t)
                        targets.forEach { m -> attachmentRepo?.deleteByOwner("task", m.id, syncManager?.dropbox) }
                        vm.deleteTask(t, wholeGroup = whole); syncManager?.notifyChanged()
                    }
                    showAddTask = false; editTask = null
                } }
            )
        }
    }

    // ── 우측: 체크리스트 패널
    AnimatedVisibility(visible = showChecklistPanel,
        enter = slideInHorizontally(initialOffsetX = {it}),
        exit  = slideOutHorizontally(targetOffsetX = {it}),
        modifier = Modifier.align(Alignment.CenterEnd)) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        Row(Modifier.fillMaxHeight()) {
            Box(modifier = Modifier
                .fillMaxHeight().width(4.dp).background(AppColors.border)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val drag = event.changes.firstOrNull() ?: break
                                if (drag.positionChange() != androidx.compose.ui.geometry.Offset.Zero) {
                                    val deltaX = drag.positionChange().x
                                    val deltaDp = with(density) { deltaX.toDp() }
                                    panelWidth = (panelWidth - deltaDp).coerceIn(minPanelWidth, maxPanelWidth)
                                    drag.consume()
                                }
                            } while (drag.pressed)
                        }
                    }
                }
                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon(
                    java.awt.Cursor(java.awt.Cursor.W_RESIZE_CURSOR)))
            )
            ChecklistPanel(checklist = editChecklist, categories = categories,
                allChecklists = rawChecklists,
                panelWidth = panelWidth,
                isExpanded = isPanelExpanded,
                onToggleExpand = { togglePanelExpand() },
                existingItems = editChecklistItems,
                attachmentRepo = attachmentRepo,
                maxAttachmentBytes = desktopRepeatSettings?.getMaxAttachmentBytes() ?: MAX_ATTACHMENT_BYTES,
                dropbox = syncManager?.dropbox,
                onAttachmentChanged = { vm.notifyAttachmentChanged() },
                onDismiss = { showAddChecklist = false; editChecklist = null; editChecklistItems = emptyList() },
                onRenameItems = { list -> vm.renameChecklistItems(list) },
                onSave = { cl, addedTitles, deletedIds, detachOnly ->
                    val orig = editChecklist
                    if (orig == null) vm.saveNewChecklist(cl, addedTitles)
                    else { vm.saveEditChecklist(orig, cl, addedTitles, deletedIds, detachOnly); vm.collapseAll() }
                    showAddChecklist = false; editChecklist = null; editChecklistItems = emptyList()
                    scope.launch { syncManager?.notifyChanged() }
                },
                onDelete = { cl, whole ->
                    if (!cl.isLocked) {
                        scope.launch {
                            val targets = if (whole) vm.clGroupMembers(cl) else listOf(cl)
                            targets.forEach { m -> attachmentRepo?.deleteByOwner("checklist", m.id, syncManager?.dropbox) }
                            vm.deleteChecklist(cl, wholeGroup = whole); syncManager?.notifyChanged()
                        }
                        showAddChecklist = false; editChecklist = null; editChecklistItems = emptyList()
                    }
                }
            )
        }
    }

    // ── 우측: D-Day 패널
    AnimatedVisibility(visible = showDDayPanel,
        enter = slideInHorizontally(initialOffsetX = {it}),
        exit  = slideOutHorizontally(targetOffsetX = {it}),
        modifier = Modifier.align(Alignment.CenterEnd)) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        Row(Modifier.fillMaxHeight()) {
            Box(modifier = Modifier
                .fillMaxHeight().width(4.dp).background(AppColors.border)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val drag = event.changes.firstOrNull() ?: break
                                if (drag.positionChange() != androidx.compose.ui.geometry.Offset.Zero) {
                                    val deltaX = drag.positionChange().x
                                    val deltaDp = with(density) { deltaX.toDp() }
                                    panelWidth = (panelWidth - deltaDp).coerceIn(minPanelWidth, maxPanelWidth)
                                    drag.consume()
                                }
                            } while (drag.pressed)
                        }
                    }
                }
                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon(
                    java.awt.Cursor(java.awt.Cursor.W_RESIZE_CURSOR)))
            )
            DDayPanel(dday = editDDay, categories = categories,
                panelWidth = panelWidth,
                isExpanded = isPanelExpanded,
                onToggleExpand = { togglePanelExpand() },
                onDismiss = { showAddDDay = false; showAddEvent = false; editDDay = null },
                asEvent = showAddEvent && editDDay == null,
                onSave = { d ->
                    vm.saveDDay(d); showAddDDay = false; showAddEvent = false; editDDay = null
                    scope.launch { syncManager?.notifyChanged() }
                    if (d.isEvent) {
                        if (!com.done.app.data.GoogleCalendar.service.isConnected)
                            com.done.app.data.GoogleCalendar.requestConnect("일정은 앱에만 저장했어요.")
                        else vm.pushEventToCalendar(d) { scope.launch { syncManager?.notifyChanged() } }
                    }
                },
                onDelete = { d -> if (!d.isLocked) { vm.deleteDDay(d); showAddDDay = false; showAddEvent = false; editDDay = null; scope.launch { syncManager?.notifyChanged() } } }
            )
        }
    }

    // ── 우측: 메모 패널
    if (showMemoPanel) {
        val pendingMemoId = remember { System.currentTimeMillis() }
        AnimatedVisibility(visible = true,
            enter = slideInHorizontally(initialOffsetX = {it}),
            exit  = slideOutHorizontally(targetOffsetX = {it}),
            modifier = Modifier.align(Alignment.CenterEnd)) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        Row(Modifier.fillMaxHeight()) {
            Box(modifier = Modifier
                .fillMaxHeight().width(4.dp).background(AppColors.border)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val drag = event.changes.firstOrNull() ?: break
                                if (drag.positionChange() != androidx.compose.ui.geometry.Offset.Zero) {
                                    val deltaX = drag.positionChange().x
                                    val deltaDp = with(density) { deltaX.toDp() }
                                    panelWidth = (panelWidth - deltaDp).coerceIn(minPanelWidth, maxPanelWidth)
                                    drag.consume()
                                }
                            } while (drag.pressed)
                        }
                    }
                }
                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon(
                    java.awt.Cursor(java.awt.Cursor.W_RESIZE_CURSOR)))
            )
                MemoPanel(memo = editingMemo, categories = categories,
                    panelWidth = panelWidth,
                    isExpanded = isPanelExpanded,
                    onToggleExpand = { togglePanelExpand() },
                    pendingId = pendingMemoId,
                    attachmentRepo = attachmentRepo, dropbox = syncManager?.dropbox,
                    onAttachmentChanged = { vm.notifyAttachmentChanged() },
                    onSave = { body, cat ->
                        if (editingMemo == null) vm.insertMemo(body, cat, pendingMemoId)
                        else vm.updateMemo(editingMemo!!, body, cat)
                        showMemoEditor = false; editingMemo = null
                        if (!isMemoMenu) vm.activateMemoMenu()
                        scope.launch { syncManager?.notifyChanged() }
                    },
                    onDelete = { editingMemo?.let { m -> if (!m.isLocked) { scope.launch { attachmentRepo?.deleteByOwner("memo", m.id, syncManager?.dropbox) }; vm.deleteMemo(m.id); showMemoEditor = false; editingMemo = null; scope.launch { syncManager?.notifyChanged() } } } },
                    onDismiss = { showMemoEditor = false; editingMemo = null }
                )
            }
        }
    }

    }  // Box (전체) 닫기

    // ── 다이얼로그
    // Top 대체 확인 다이얼로그
    if (showTopConfirm) AlertDialog(
        onDismissRequest = { showTopConfirm = false; topConfirmNewKey = "" },
        title = { Text("Top 변경", style = AppType.title) },
        text  = { Text("이미 Top으로 지정된 항목이 있습니다.\n대체할까요?", style = AppType.body) },
        confirmButton = { Button(onClick = {
            setTop(topConfirmNewKey)
            showTopConfirm = false; topConfirmNewKey = ""
        }) { Text("대체") } },
        dismissButton = { TextButton(onClick = { showTopConfirm = false; topConfirmNewKey = "" }) { Text("취소") } })

    if (bulkOpen) BulkEditDialog(
        vm = vm, categories = categories, preselected = bulkPre,
        initialPattern = if (bulkPre.isEmpty()) searchQuery.trim() else "",
        onDismiss = { bulkOpen = false },
        onChanged = { syncManager?.notifyChanged() },
        onApplied = { _, _ -> bulkOpen = false })

    if (catPickerOpen) CategoryPickDialog(
        title = "카테고리 변경 (${selected.size}개)",
        categories = categories,
        onDismiss = { catPickerOpen = false },
        onPick = { cat ->
            catPickerOpen = false
            val keys = selected.toList()
            scope.launch {
                val r = vm.setCategoryFor(keys, cat)
                syncManager?.notifyChanged()
                catResultMsg = "${r.changes.size}개 항목의 " +
                    (if (cat == null) "카테고리를 해제했어요" else "카테고리를 '$cat'(으)로 바꿨어요") +
                    (if (r.locked > 0) " · 잠긴 ${r.locked}개 제외" else "")
                catResult = r
            }
        })

    if (deleteConfirm) AlertDialog(
        onDismissRequest = { deleteConfirm = false },
        title = { Text("삭제 확인", style = AppType.title) },
        text  = {
            val hasRepeatInSelection = selected.any { key ->
                when {
                    key.startsWith("T:") -> key.removePrefix("T:").toLongOrNull()
                        ?.let { id -> tasks.find { it.id == id }?.repeatGroupId != null } ?: false
                    key.startsWith("C:") -> key.removePrefix("C:").toLongOrNull()
                        ?.let { id -> checklists.find { it.id == id }?.repeatGroupId != null } ?: false
                    else -> false
                }
            }
            Text("선택한 ${selected.size}개 항목을 삭제할까요?\n휴지통으로 이동하며 30일 안에 복구할 수 있어요." +
                if (hasRepeatInSelection) "\n반복 항목은 선택한 회차만 삭제됩니다." else "",
                style = AppType.body)
        },
        confirmButton = { Button(onClick = {
            scope.launch {
                // 첨부파일 먼저 정리
                selected.forEach { key ->
                    when {
                        key.startsWith("T:") -> key.removePrefix("T:").toLongOrNull()
                            ?.let { attachmentRepo?.deleteByOwner("task", it, syncManager?.dropbox) }
                        key.startsWith("C:") -> key.removePrefix("C:").toLongOrNull()
                            ?.let { attachmentRepo?.deleteByOwner("checklist", it, syncManager?.dropbox) }
                    }
                }
                vm.deleteSelected(); scope.launch { syncManager?.notifyChanged() }
            }
            deleteConfirm = false
        },
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.danger)) { Text("삭제", color = Color.White) } },
        dismissButton = { TextButton(onClick = { deleteConfirm = false }) { Text("취소") } })

    if (copyConfirm) AlertDialog(
        onDismissRequest = { copyConfirm = false },
        title = { Text("복사 확인", style = AppType.title) },
        text  = { Text("선택한 ${selected.size}개를 복사할까요?", style = AppType.body) },
        confirmButton = { Button(onClick = { scope.launch { vm.copySelected() }; copyConfirm = false }) { Text("복사") } },
        dismissButton = { TextButton(onClick = { copyConfirm = false }) { Text("취소") } })

    // ChecklistPanel, DDayPanel, MemoPanel → 상단 Row 레이아웃 참조
    // TaskDialog → TaskPanel로 대체됨

    addItemForCl?.let { clId ->
        AddItemDialog(onDismiss = { addItemForCl = null },
            onSave = { title -> vm.addChecklistItem(clId, title); addItemForCl = null })
    }

}

// ── 작은 텍스트 버튼
@Composable
fun IconTextButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Row(modifier = Modifier
        .background(AppColors.surfaceElevated, RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(12.dp), tint = AppColors.textSecondary)
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = AppType.caption, color = AppColors.textSecondary)
    }
}

// ── 마감일 태그 (스크린샷: 파란 알약)
@Composable
fun DueTag(dateStr: String?, timeStr: String? = null, startDateStr: String? = null, isDone: Boolean = false) {
    if (dateStr.isNullOrBlank()) return
    val overdue  = DateUtil.isOverdue(dateStr, timeStr)
    val isToday  = DateUtil.isToday(dateStr)
    val display  = if (!startDateStr.isNullOrBlank()) {
        if (isDone) "기간종료"
        else runCatching {
            val today = java.time.LocalDate.now()
            val s = java.time.LocalDate.parse(startDateStr)
            val e = java.time.LocalDate.parse(dateStr)
            val passed = java.time.temporal.ChronoUnit.DAYS.between(s, today).coerceAtLeast(0)
            val remain = java.time.temporal.ChronoUnit.DAYS.between(today, e).coerceAtLeast(0)
            "+${passed}일/-${remain}일"
        }.getOrElse { DateUtil.formatDisplay(dateStr, timeStr) }
    } else DateUtil.formatDisplay(dateStr, timeStr)
    val bgColor  = when { isDone -> AppColors.surfaceElevated; overdue -> AppColors.overdueBg; isToday -> AppColors.dueTodayBg; else -> AppColors.dueBg }
    val txtColor = when { isDone -> AppColors.textHint; overdue -> AppColors.overdueText; isToday -> AppColors.dueTodayText; else -> AppColors.dueText }
    Box(modifier = Modifier.background(bgColor, RoundedCornerShape(6.dp))
        .padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(display,
            style = AppType.badge, color = txtColor, fontWeight = FontWeight.Medium)
    }
}

// ── 원형 체크박스 (스크린샷 스타일)
@Composable
fun CircleCheckbox(checked: Boolean, onCheckedChange: () -> Unit, enabled: Boolean = true, half: Boolean = false) {
    val halfColor = AppColors.primary
    Box(modifier = Modifier
        .size(20.dp)
        .clip(CircleShape)
        .border(1.5.dp, if (checked || half) AppColors.primary else AppColors.textHint, CircleShape)
        .background(if (checked) AppColors.primary else Color.Transparent, CircleShape)
        .then(if (half && !checked) Modifier.drawBehind {
            // 진행 중: 왼쪽 반원 채움
            drawArc(color = halfColor, startAngle = 90f, sweepAngle = 180f, useCenter = true)
        } else Modifier)
        .clickable(enabled = enabled, onClick = onCheckedChange),
        contentAlignment = Alignment.Center) {
        if (checked) Icon(Icons.Default.Check, null, modifier = Modifier.size(11.dp), tint = Color.White)
    }
}

// ── 상세 패널
@Composable
fun TaskDetailPanel(task: TaskModel, categories: List<String>,
                    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
                    syncManager: com.done.app.data.DesktopSyncManager? = null,
                    onDismiss: () -> Unit, onToggleDone: () -> Unit, onEdit: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.surfaceElevated),
        elevation = CardDefaults.cardElevation(12.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(task.title, style = AppType.title.copy(fontSize = 15.sp),
                    modifier = Modifier.weight(1f),
                    color = if (task.isDone) AppColors.textDone else AppColors.textPrimary,
                    textDecoration = if (task.isDone) TextDecoration.LineThrough else null)
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, null, modifier = Modifier.size(14.dp), tint = AppColors.textHint)
                }
            }
            HorizontalDivider(color = AppColors.border)

            // 완료 체크
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleDone).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CircleCheckbox(checked = task.isDone, onCheckedChange = onToggleDone)
                Spacer(Modifier.width(12.dp))
                Text(if (task.isDone) "완료됨 — 다시 열기" else "완료로 표시", style = AppType.body,
                    color = if (task.isDone) AppColors.accent else AppColors.textPrimary)
            }
            if (!task.category.isNullOrBlank()) {
                val color = catColor(categories, task.category!!)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(4.dp).height(14.dp).background(color, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text(task.category!!, style = AppType.body, color = AppColors.textSecondary)
                }
            }
            // 시작날짜
            if (!task.startDate.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CalendarToday, null,
                        modifier = Modifier.size(13.dp), tint = AppColors.textSecondary)
                    Spacer(Modifier.width(8.dp))
                    Text("시작  ", style = AppType.caption, color = AppColors.textHint)
                    val fmt  = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                    val disp = java.time.format.DateTimeFormatter.ofPattern("yy.MM.dd(E)", java.util.Locale.KOREAN)
                    val label = runCatching { java.time.LocalDate.parse(task.startDate, fmt).format(disp) }.getOrElse { task.startDate!! }
                    Box(modifier = Modifier.background(AppColors.dueBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(label, style = AppType.badge, color = AppColors.dueText, fontWeight = FontWeight.Medium)
                    }
                }
            }
            // 마감일
            if (!task.dueDate.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CalendarToday, null,
                        modifier = Modifier.size(13.dp), tint = AppColors.textSecondary)
                    Spacer(Modifier.width(8.dp))
                    Text("마감  ", style = AppType.caption, color = AppColors.textHint)
                    val fmt  = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                    val disp = java.time.format.DateTimeFormatter.ofPattern("yy.MM.dd(E)", java.util.Locale.KOREAN)
                    val overdue = DateUtil.isOverdue(task.dueDate, task.dueTime)
                    val dateLabel = runCatching { java.time.LocalDate.parse(task.dueDate, fmt).format(disp) }.getOrElse { task.dueDate!! }
                    val timeLabel = if (!task.dueTime.isNullOrBlank()) {
                        val parts = task.dueTime!!.split(":")
                        val h = parts[0].toIntOrNull() ?: 0
                        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        val ampm = if (h < 12) "오전" else "오후"
                        val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
                        " $ampm$h12:${m.toString().padStart(2, '0')}"
                    } else ""
                    val bgColor  = when { overdue -> AppColors.overdueBg; else -> AppColors.dueBg }
                    val txtColor = when { overdue -> AppColors.overdueText; else -> AppColors.dueText }
                    Box(modifier = Modifier.background(bgColor, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text("$dateLabel$timeLabel", style = AppType.badge, color = txtColor, fontWeight = FontWeight.Medium)
                    }
                }
            }
            // 완료일 — completedAt이 있는 경우만 표시
            if (task.isDone && task.completedAt != null) {
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = task.completedAt!! }
                val yr  = cal.get(java.util.Calendar.YEAR)
                val mo  = cal.get(java.util.Calendar.MONTH) + 1
                val d   = cal.get(java.util.Calendar.DAY_OF_MONTH)
                val h   = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val m   = cal.get(java.util.Calendar.MINUTE)
                val ampm = if (h < 12) "오전" else "오후"
                val h12  = if (h == 0) 12 else if (h > 12) h - 12 else h
                val timeStr = "$ampm $h12:${String.format("%02d", m)}"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null,
                        modifier = Modifier.size(13.dp), tint = AppColors.accent)
                    Spacer(Modifier.width(8.dp))
                    Text("완료  ", style = AppType.caption, color = AppColors.textHint)
                    Box(modifier = Modifier.background(AppColors.accentLight, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text("${yr}년 ${mo}월 ${d}일(${"일월화수목금토"[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]})  $timeStr",
                            style = AppType.badge, color = AppColors.accent,
                            fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (task.repeat != RepeatType.NONE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Repeat, null, modifier = Modifier.size(13.dp), tint = AppColors.textSecondary)
                    Spacer(Modifier.width(8.dp))
                    Text(task.repeat.displayName(), style = AppType.body, color = AppColors.textSecondary)
                }
            }
            if (task.note.isNotBlank()) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Notes, null, modifier = Modifier.size(13.dp).padding(top = 1.dp), tint = AppColors.textHint)
                    Spacer(Modifier.width(8.dp))
                    Text(task.note, style = AppType.body, color = AppColors.textSecondary)
                }
            }
            // 첨부파일 읽기 전용 (바텀시트 하단)
            if (attachmentRepo != null) {
                HorizontalDivider(color = AppColors.border)
                AttachmentReadOnlySection(
                    ownerType = "task",
                    ownerId = task.id,
                    attachmentRepo = attachmentRepo,
                    dropbox = syncManager?.dropbox,
                    showImageGallery = false
                )
            }
            HorizontalDivider(color = AppColors.border)
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onEdit).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Default.Edit, null, modifier = Modifier.size(13.dp), tint = AppColors.primary)
                Spacer(Modifier.width(6.dp))
                Text("편집", style = AppType.body, color = AppColors.primary, fontWeight = FontWeight.Medium)
            }
        }
    }
}

// ── 섹션 헤더
@Composable fun SectionHeaderRow(label: String, collapseKey: String? = null, collapsed: Boolean = false, count: Int = 0) {
    Row(modifier = Modifier.fillMaxWidth()
            .then(if (collapseKey != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable { TodayCollapse.toggle(collapseKey) } else Modifier)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // 접을 수 있는 섹션(오늘 메뉴의 금주/차주/3주간/지연/현지): 화살표 + 접혔을 때 개수
        if (collapseKey != null) {
            Icon(if (collapsed) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowDown, null,
                tint = AppColors.textSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(2.dp))
        }
        if (label.startsWith("오늘  ")) {
            // 오늘 섹션: 오늘 날짜 부분을 강조색으로
            val head = "오늘"; val dateTxt = label.removePrefix("오늘")
            Text(androidx.compose.ui.text.buildAnnotatedString {
                withStyle(androidx.compose.ui.text.SpanStyle(color = AppColors.textSecondary)) { append(head) }
                withStyle(androidx.compose.ui.text.SpanStyle(color = AppColors.primary)) { append(dateTxt) }
            }, style = AppType.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold))
        } else
        Text(label.uppercase(),
            style = AppType.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = AppColors.textSecondary))
        if (collapseKey != null && collapsed && count > 0) {
            Spacer(Modifier.width(6.dp))
            Text("$count", style = AppType.label.copy(fontSize = 11.sp, color = AppColors.primary))
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(AppColors.border))
    }
}

// ── 할일 행 (원형 체크박스 + 인라인 태그)
@OptIn(ExperimentalFoundationApi::class)
@Composable fun TaskRow(task: TaskModel, isSelected: Boolean, categories: List<String>,
                         onCheck: () -> Unit, onClick: () -> Unit, onLongClick: () -> Unit,
                         onEdit: () -> Unit, onDelete: () -> Unit,
                         forceOverdue: Boolean = false,
                         isTop: Boolean = false, onTop: () -> Unit = {},
                         onLock: () -> Unit = {},
                         attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
                         attachmentTick: Long = 0L) {
    val overdue = forceOverdue || (!task.isDone && DateUtil.isOverdue(task.dueDate, task.dueTime))
    val bg = when { isSelected -> AppColors.selectedBg; else -> Color.Transparent }
    val catClr = task.category?.let { catColor(categories, it) }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(bg)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {

        // 카테고리 왼쪽 컬러 바 (스크린샷 스타일)
        if (catClr != null) {
            Box(Modifier.width(3.dp).height(28.dp).background(catClr, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(8.dp))
        } else {
            Spacer(Modifier.width(11.dp))
        }

        CircleCheckbox(checked = task.isDone, onCheckedChange = onCheck)
        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (task.isLocked) {
                    Text("🔒 ", style = AppType.body, color = AppColors.textHint)
                }
                Text(task.title, style = AppType.body,
                    color = when { task.isDone -> AppColors.textDone; overdue -> AppColors.danger; else -> AppColors.textPrimary },
                    textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                    maxLines = 1)
            }
            // 하단 서브라인: 카테고리 태그 + 마감일 태그 (스크린샷처럼 행 안에)
            if (!task.dueDate.isNullOrBlank() || task.repeat != RepeatType.NONE) {
                Spacer(Modifier.height(3.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!task.category.isNullOrBlank() && catClr != null) {
                        Text(task.category!!, style = AppType.badge.copy(fontSize = 10.sp),
                            color = catClr)
                    }
                    if (task.repeat != RepeatType.NONE) {
                        Text("↻ ${task.repeat.displayName()}", style = AppType.badge,
                            color = AppColors.accent)
                    }
                }
            }
        }

        Spacer(Modifier.width(8.dp))
        // OD 칩: 완료된 항목 중 마감기한이 지난 후에 완료된 경우
        val isOD = task.isDone && !task.dueDate.isNullOrBlank() && task.completedAt != null && run {
            val completedDate = java.time.Instant.ofEpochMilli(task.completedAt!!)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            completedDate > task.dueDate!!
        }
        if (isOD) {
            Box(Modifier.background(AppColors.surfaceElevated, RoundedCornerShape(3.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)) {
                Text("OD", style = AppType.badge.copy(fontSize = 8.sp), color = AppColors.danger)
            }
            Spacer(Modifier.width(4.dp))
        }
        DueTag(task.dueDate, task.dueTime, task.startDate, task.isDone)
        // Lock 아이콘
        if (task.isLocked) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.Lock, null,
                modifier = Modifier.size(10.dp).clickable { onLock() }, tint = AppColors.textHint)
        }
        // 첨부파일 클립 아이콘
        if (attachmentRepo != null) {
            var hasAttach by remember(task.id) { mutableStateOf(false) }
            LaunchedEffect(task.id, attachmentTick) {
                hasAttach = attachmentRepo.getByOwner("task", task.id).isNotEmpty()
            }
            if (hasAttach) {
                Spacer(Modifier.width(3.dp))
                Icon(Icons.Default.AttachFile, null,
                    modifier = Modifier.size(10.dp), tint = AppColors.textHint)
            }
        }
        // Top 핀 아이콘
        if (isTop) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.PushPin, null,
                modifier = Modifier.size(10.dp), tint = AppColors.accent)
        }
        Spacer(Modifier.width(8.dp))
    }
}

// ── 체크리스트 헤더 행
@OptIn(ExperimentalFoundationApi::class)
@Composable fun ChecklistHeaderRow(
    cl: ChecklistModel, doneCount: Int, totalCount: Int,
    expanded: Boolean, isSelected: Boolean, categories: List<String>,
    onCheck: () -> Unit, onClick: () -> Unit, onLongClick: () -> Unit,
    onEdit: () -> Unit, onDelete: () -> Unit,
    isTop: Boolean = false, onTop: () -> Unit = {},
    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
    attachmentTick: Long = 0L) {
    val overdue = !cl.isDone && DateUtil.isOverdue(cl.dueDate, cl.dueTime)
    val bg = when { isSelected -> AppColors.selectedBg; else -> Color.Transparent }
    val catClr = cl.category?.let { catColor(categories, it) }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
        .clip(RoundedCornerShape(10.dp))
        .background(bg)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {

        if (catClr != null) {
            Box(Modifier.width(3.dp).height(28.dp).background(catClr, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(8.dp))
        } else {
            Spacer(Modifier.width(11.dp))
        }

        // 완료 체크박스
        CircleCheckbox(checked = cl.isDone, onCheckedChange = onCheck)
        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (cl.isLocked) Text("🔒 ", style = AppType.body, color = AppColors.textHint)
                Text(cl.title, style = AppType.body, fontWeight = FontWeight.Medium,
                    color = when { cl.isDone -> AppColors.textDone; overdue -> AppColors.danger; else -> AppColors.textPrimary },
                    textDecoration = if (cl.isDone) TextDecoration.LineThrough else null, maxLines = 1)
            }
            if (!cl.category.isNullOrBlank() || cl.repeat != RepeatType.NONE) {
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!cl.category.isNullOrBlank() && catClr != null)
                        Text(cl.category!!, style = AppType.badge.copy(fontSize = 10.sp), color = catClr)
                    if (cl.repeat != RepeatType.NONE)
                        Text("↻ ${cl.repeat.displayName()}", style = AppType.badge, color = AppColors.accent)
                }
            }
        }

        Spacer(Modifier.width(8.dp))
        // 하위항목 완료 카운트 (totalCount > 0일 때만)
        if (totalCount > 0) {
            val allDone = doneCount == totalCount
            Box(modifier = Modifier
                .background(
                    if (allDone) AppColors.dueTodayBg else AppColors.surfaceElevated,
                    RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp)) {
                Text("$doneCount/$totalCount",
                    style = AppType.badge,
                    color = if (allDone) AppColors.dueTodayText else AppColors.textSecondary,
                    fontWeight = if (allDone) FontWeight.Bold else FontWeight.Normal)
            }
            Spacer(Modifier.width(4.dp))
        }
        // OD 칩: 완료된 항목 중 마감기한이 지난 후에 완료된 경우
        val isOD = cl.isDone && !cl.dueDate.isNullOrBlank() && cl.completedAt != null && run {
            val completedDate = java.time.Instant.ofEpochMilli(cl.completedAt!!)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            completedDate > cl.dueDate!!
        }
        if (isOD) {
            Box(Modifier.background(AppColors.surfaceElevated, RoundedCornerShape(3.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)) {
                Text("OD", style = AppType.badge.copy(fontSize = 8.sp), color = AppColors.danger)
            }
            Spacer(Modifier.width(4.dp))
        }
        // 마감일 태그 (주간운동은 이름에 주차가 있어 기간 칩 생략)
        if (!com.done.app.util.WeeklyExerciseCalc.isWeeklyExercise(cl.title)) {
            DueTag(cl.dueDate, cl.dueTime, cl.startDate, cl.isDone)
            Spacer(Modifier.width(4.dp))
        }
        // 첨부파일 클립 아이콘
        if (attachmentRepo != null) {
            var hasAttach by remember(cl.id) { mutableStateOf(false) }
            LaunchedEffect(cl.id, attachmentTick) {
                hasAttach = attachmentRepo.getByOwner("checklist", cl.id).isNotEmpty()
            }
            if (hasAttach) {
                Icon(Icons.Default.AttachFile, null,
                    modifier = Modifier.size(10.dp), tint = AppColors.textHint)
                Spacer(Modifier.width(2.dp))
            }
        }
        // expand 화살표 — 우측 끝
        Icon(if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.ChevronRight,
            null, modifier = Modifier.size(16.dp), tint = AppColors.textHint)
        if (isTop) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.PushPin, null,
                modifier = Modifier.size(10.dp), tint = AppColors.accent)
        }
        Spacer(Modifier.width(4.dp))
    }
}

// ── ClInfo (expand 시 상단 메타)
@Composable fun ChecklistInfoRow(cl: ChecklistModel) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // 칩 행: 날짜·완료 태그
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(start = 28.dp, end = 4.dp, top = 2.dp, bottom = if (cl.note.isNotBlank()) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 시작날짜
            if (!cl.startDate.isNullOrBlank()) {
                val fmt  = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                val disp = java.time.format.DateTimeFormatter.ofPattern("M.d(E)", java.util.Locale.KOREAN)
                val label = runCatching { java.time.LocalDate.parse(cl.startDate, fmt).format(disp) }.getOrElse { cl.startDate!! }
                Text("시작", style = AppType.label.copy(fontSize = 9.sp), color = AppColors.textHint)
                Box(modifier = Modifier.background(AppColors.dueBg, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(label, style = AppType.badge, color = AppColors.dueText)
                }
            }
            // 마감일
            if (!cl.dueDate.isNullOrBlank()) {
                val fmt  = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
                val disp = java.time.format.DateTimeFormatter.ofPattern("M.d(E)", java.util.Locale.KOREAN)
                val overdue = DateUtil.isOverdue(cl.dueDate, cl.dueTime)
                val label = runCatching { java.time.LocalDate.parse(cl.dueDate, fmt).format(disp) }.getOrElse { cl.dueDate!! }
                val bgColor  = if (overdue) AppColors.overdueBg else AppColors.dueBg
                val txtColor = if (overdue) AppColors.overdueText else AppColors.dueText
                Text("마감", style = AppType.label.copy(fontSize = 9.sp), color = AppColors.textHint)
                Box(modifier = Modifier.background(bgColor, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(label, style = AppType.badge, color = txtColor)
                }
            }
            // 완료일
            if (cl.isDone && cl.completedAt != null) {
                val cal  = java.util.Calendar.getInstance().apply { timeInMillis = cl.completedAt!! }
                val mo   = cal.get(java.util.Calendar.MONTH) + 1
                val d    = cal.get(java.util.Calendar.DAY_OF_MONTH)
                val h    = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val m    = cal.get(java.util.Calendar.MINUTE)
                val ampm = if (h < 12) "오전" else "오후"
                val h12  = if (h == 0) 12 else if (h > 12) h - 12 else h
                Text("완료", style = AppType.label.copy(fontSize = 9.sp), color = AppColors.textHint)
                Box(modifier = Modifier.background(AppColors.accentLight, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)) {
                    val dw   = "일월화수목금토"[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
                    Text("${mo}.${d}($dw) $ampm $h12:${String.format("%02d", m)}",
                        style = AppType.badge, color = AppColors.accent)
                }
            }
        }
        // 메모 행 (있을 때만)
        if (cl.note.isNotBlank()) {
            Text(
                text = cl.note,
                style = AppType.caption,
                color = AppColors.textSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)
            )
        }
    }
}

// ── 체크리스트 하위항목
@Composable fun ChecklistSubRow(item: ChecklistItemModel, onCheck: () -> Unit, onDelete: () -> Unit, onMemoSave: (ChecklistItemModel, String?) -> Unit = { _, _ -> }, exerciseMemo: Boolean = false,
                                exerciseWeekDate: String? = null, onExerciseSave: (ChecklistItemModel, String) -> Unit = { _, _ -> }) {
    var editingMemo by remember(item.id) { mutableStateOf(false) }
    var memoText by remember(item.id) { mutableStateOf(item.memo ?: "") }
    var hasFocusedOnce by remember(item.id) { mutableStateOf(false) }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val memoScope = rememberCoroutineScope()
    var showExercisePicker by remember { mutableStateOf(false) }

    // 주간운동은 체크하려면 운동 기록(메모)을 먼저 입력 → 저장하면 자동으로 완료 체크
    val doCheck: () -> Unit = { if (exerciseMemo && !item.isDone) showExercisePicker = true else onCheck() }

    // 포커스를 잃으면 메모는 즉시 저장하고, 입력칸을 없애는 화면 전환만 다음 프레임으로 미룸
    // (포커스·클릭 이벤트 처리 도중에 입력칸을 없애면 'unattached node' 오류가 남)
    fun saveMemoLater() {
        if (!hasFocusedOnce) return           // 중복 저장 방지
        hasFocusedOnce = false
        val trimmed = memoText.take(27)
        if (trimmed != (item.memo ?: "")) onMemoSave(item, trimmed.ifBlank { null })
        memoScope.launch { kotlinx.coroutines.yield(); editingMemo = false }
    }

    Row(modifier = Modifier.fillMaxWidth()
        .padding(start = 28.dp, end = 4.dp, top = 1.dp, bottom = 1.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(AppColors.surface)
        .clickable(enabled = !editingMemo, onClick = doCheck)   // 모디파이어 구조를 바꾸지 않고 활성 여부만 전환
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CircleCheckbox(checked = item.isDone, onCheckedChange = doCheck)
        Spacer(Modifier.width(10.dp))
        // 제목이 먼저 자리를 잡고, 메모는 남는 폭에서 한 줄로 표시(넘치면 …)
        Text(item.title, style = AppType.body, maxLines = 1,
            color = if (item.isDone) AppColors.textDone else AppColors.textSecondary,
            textDecoration = if (item.isDone) TextDecoration.LineThrough else null)

        if (editingMemo) {
            Spacer(Modifier.weight(1f))   // 입력칸을 우측 끝으로
            Box(
                modifier = Modifier.widthIn(min = 80.dp, max = 300.dp)   // 최대 27자 정도까지만
                    .background(AppColors.surfaceElevated, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = memoText,
                    onValueChange = { if (it.length <= 27) memoText = it },
                    textStyle = AppType.caption.copy(color = AppColors.textPrimary),
                    singleLine = true,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.primary),
                    modifier = Modifier.focusRequester(focusRequester)
                        .onFocusChanged { fs ->
                            if (fs.isFocused) {
                                hasFocusedOnce = true
                            } else if (hasFocusedOnce) {
                                saveMemoLater()
                            }
                        },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { focusManager.clearFocus() })   // 포커스 해제 → onFocusChanged에서 저장
                )
            }
            LaunchedEffect(editingMemo) {
                if (editingMemo) {
                    kotlinx.coroutines.delay(50)
                    runCatching { focusRequester.requestFocus() }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable {
                        if (exerciseMemo) {
                            showExercisePicker = true
                        } else {
                            memoText = item.memo ?: ""
                            editingMemo = true
                        }
                    }
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    if (!item.memo.isNullOrBlank()) "· ${item.memo}" else "+메모",
                    style = AppType.caption, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = if (!item.memo.isNullOrBlank()) AppColors.textHint else AppColors.textHint.copy(alpha = 0.6f)
                )
            }
        }
    }

    if (showExercisePicker) {
        ExerciseMemoDialog(
            initial = item.memo,
            weekDate = exerciseWeekDate,
            onDismiss = { showExercisePicker = false },
            onSave = { memo ->
                showExercisePicker = false
                if (memo.isBlank()) { if (!item.memo.isNullOrBlank() || item.isDone) onExerciseSave(item, "") }
                else if (memo != (item.memo ?: "") || !item.isDone) onExerciseSave(item, memo)
            }
        )
    }
}

// ── 편집 버튼 행
@Composable fun ChecklistEditButtonRow(onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth()
        .padding(start = 28.dp, end = 4.dp, top = 1.dp, bottom = 4.dp)
        .clip(RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        Icon(Icons.Default.Edit, null, modifier = Modifier.size(12.dp), tint = AppColors.textHint)
        Spacer(Modifier.width(5.dp))
        Text("편집", style = AppType.caption, color = AppColors.textHint)
    }
}

// ── 항목 추가 행
@Composable fun ChecklistAddRow(onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth()
        .padding(start = 28.dp, end = 4.dp, top = 1.dp, bottom = 3.dp)
        .clip(RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Add, null, modifier = Modifier.size(12.dp), tint = AppColors.textHint)
        Spacer(Modifier.width(6.dp))
        Text("항목 추가", style = AppType.caption, color = AppColors.textHint)
    }
}

// ── 항목 추가 다이얼로그
@Composable fun AddItemDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("항목 추가", style = AppType.title) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it },
                label = { Text("항목 이름", style = AppType.caption) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, textStyle = AppType.body,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppColors.primary,
                    unfocusedBorderColor = AppColors.border))
        },
        confirmButton = { Button(onClick = { if (text.isNotBlank()) onSave(text.trim()) }) { Text("추가") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } })
}

// ── 목록 빌드
fun buildListItems(
    tasks: List<TaskModel>, cls: List<ChecklistModel>,
    sort: SortOrder, expandedId: Long?, expandedItems: List<ChecklistItemModel>,
    vm: HomeViewModel? = null, isTodayMenu: Boolean = false,
    itemCounts: Map<Long, Pair<Int,Int>> = emptyMap(),
    ddays: List<com.done.app.model.DDayModel> = emptyList(),
    topKey: String = "",
    hideCompletedToday: Boolean = false,
    hideCompletedGlobal: Boolean = false
): List<ListItem> {
    val result = mutableListOf<ListItem>()
    // 비-오늘 메뉴에서 완료숨김 필터 적용 (완료탭·캘린더 필터 제외)
    val effectiveTasks = if (!isTodayMenu && hideCompletedGlobal) tasks.filter { !it.isDone } else tasks
    val effectiveCls   = if (!isTodayMenu && hideCompletedGlobal) cls.filter { !it.isDone } else cls
    val effectiveDdays = if (!isTodayMenu && hideCompletedGlobal) ddays.filter { !it.isDone } else ddays
    fun dueDateKey(d: String?) = if (d.isNullOrBlank()) "9999-99-99" else d
    // 내림차순용: 마감일 없는 항목은 맨 뒤로
    fun dueDateKeyDesc(d: String?) = if (d.isNullOrBlank()) "" else d
    fun taskTopKey(id: Long) = "task_$id"
    fun clTopKey(id: Long)   = "cl_$id"

    // ClHeader 생성 시 itemCounts 캐시에서 항목 수 가져옴
    fun makeClHeader(cl: ChecklistModel): ListItem.ClHeader {
        val isExpanded = expandedId == cl.id
        val expItems = if (isExpanded) expandedItems else emptyList()
        val counts = itemCounts[cl.id]
        val done  = if (isExpanded) expItems.count { it.isDone } else counts?.first ?: 0
        val total = counts?.second ?: expItems.size
        return ListItem.ClHeader(cl, done, total, isExpanded, isTop = clTopKey(cl.id) == topKey)
    }

    fun makeTask(t: TaskModel) = ListItem.Task(t, isTop = taskTopKey(t.id) == topKey)

    fun addCl(cl: ChecklistModel) {
        result.add(makeClHeader(cl))
        val items = if (expandedId == cl.id) expandedItems else emptyList()
        if (expandedId == cl.id) {
            result.add(ListItem.ClInfo(cl))
            items.forEach { result.add(ListItem.ClSub(it)) }
            result.add(ListItem.ClEditButton(cl))
            result.add(ListItem.ClAttachments(cl))  // 하위항목 맨 마지막에 첨부파일
        }
    }
    fun addMixed(item: Any) {
        when (item) {
            is TaskModel -> result.add(makeTask(item))
            is ChecklistModel -> addCl(item)
            is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
        }
    }
    // ── 오늘 메뉴: 2섹션
    if (isTodayMenu && vm != null) {
        fun <T> sortSection(list: List<T>, key: (T) -> String?): List<T> {
            val dk: (T) -> String = { key(it) ?: "9999-99-99" }
            return if (sort == SortOrder.DESC) list.sortedByDescending(dk) else list.sortedBy(dk)
        }
        fun addSection(secTasks: List<TaskModel>, secCls: List<ChecklistModel>, secDDs: List<com.done.app.model.DDayModel> = emptyList()) {
            when (sort) {
                SortOrder.BY_TYPE -> {
                    secDDs.sortedWith(compareByDescending<com.done.app.model.DDayModel>   { evKey(it, "")    }.thenBy { it.id }).forEach { result.add(ListItem.DDay(it)) }
                    secCls.sortedWith(compareByDescending<com.done.app.model.ChecklistModel>   { tdKey(it.dueDate, it.dueTime, "") }.thenBy { it.id }).forEach { addCl(it) }
                    secTasks.sortedWith(compareByDescending<com.done.app.model.TaskModel> { tdKey(it.dueDate, it.dueTime, "") }.thenBy { it.id }).forEach { result.add(makeTask(it)) }
                }
                SortOrder.BY_TYPE_ASC -> {
                    secDDs.sortedWith(compareBy<com.done.app.model.DDayModel>   { evKey(it)    }.thenBy { it.id }).forEach { result.add(ListItem.DDay(it)) }
                    secCls.sortedWith(compareBy<com.done.app.model.ChecklistModel>   { tdKey(it.dueDate, it.dueTime) }.thenBy { it.id }).forEach { addCl(it) }
                    secTasks.sortedWith(compareBy<com.done.app.model.TaskModel> { tdKey(it.dueDate, it.dueTime) }.thenBy { it.id }).forEach { result.add(makeTask(it)) }
                }
                SortOrder.BY_CATEGORY -> {
                    val all = sortSection(secDDs)   { it.dday    }.map { (it.category ?: "") to (ListItem.DDay(it) as Any) } +
                              sortSection(secCls)   { it.dueDate }.map { (it.category ?: "") to (makeClHeader(it) as Any) } +
                              sortSection(secTasks) { it.dueDate }.map { (it.category ?: "") to (makeTask(it) as Any) }
                    all.groupBy { it.first }.entries.sortedBy { if (it.key.isEmpty()) "￿" else it.key }
                        .forEach { (_, items) -> items.forEach { (_, item) ->
                            when (item) {
                                is ListItem.Task     -> result.add(item)
                                is ListItem.DDay     -> result.add(item)
                                is ListItem.ClHeader -> addCl(item.cl)
                                else -> Unit
                            }
                        }}
                }
                SortOrder.BY_TITLE -> {
                    val combined = mutableListOf<Pair<String, Any>>()
                    secDDs.forEach   { combined.add(it.title to it) }
                    secCls.forEach   { combined.add(it.title to it) }
                    secTasks.forEach { combined.add(it.title to it) }
                    combined.sortedBy { it.first.lowercase() }.forEach { (_, item) ->
                        when (item) {
                            is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
                            is ChecklistModel -> addCl(item)
                            is TaskModel -> result.add(ListItem.Task(item))
                        }
                    }
                }
                else -> {
                    val asc = sort != SortOrder.DESC
                    val combined = mutableListOf<Pair<String, Any>>()
                    secDDs.forEach   { combined.add(evKey(it) to it) }
                    secCls.forEach   { combined.add(tdKey(it.dueDate, it.dueTime) to it) }
                    secTasks.forEach { combined.add(tdKey(it.dueDate, it.dueTime) to it) }
                    val sorted = if (asc) combined.sortedBy { it.first } else combined.sortedByDescending { it.first }
                    sorted.forEach { (_, item) ->
                        when (item) {
                            is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
                            is ChecklistModel -> addCl(item)
                            is TaskModel -> result.add(ListItem.Task(item))
                        }
                    }
                }
            }
        }
        // Top 항목 맨 앞 (날짜/완료 무관 - filteredTasks/cls에 이미 포함됨)
        if (topKey.isNotBlank()) {
            val topTask = tasks.find { taskTopKey(it.id) == topKey }
            val topCl   = cls.find   { clTopKey(it.id)   == topKey }
            when {
                topTask != null -> result.add(makeTask(topTask))
                topCl   != null -> addCl(topCl)
            }
        }

        val todayTasks = vm.todayTasks(tasks).filter { taskTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        val todayCls   = vm.todayChecklists(cls).filter { clTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        // 완료숨김: 완료 체크한 D-Day, 종료된(또는 완료 체크한) 일정도 할일과 같은 규칙으로 숨김
        //  (완료숨김 꺼짐이면 D-Day는 당일까지, 일정은 종료일 자정까지 체크된 채로 표시)
        val nowDt = java.time.LocalDateTime.now()
        fun evDone(e: com.done.app.model.DDayModel) = e.isDone || e.eventState(nowDt) == 2
        val todayDDs   = vm.todayDDays(ddays).filter { !hideCompletedToday || !it.isDone }
        val todayEvs   = vm.todayEvents(ddays).filter { !hideCompletedToday || !evDone(it) }
        val weekEvs    = vm.thisWeekEvents(ddays).filter { !hideCompletedToday || !evDone(it) }
        val nextEvs    = vm.nextWeekEvents(ddays).filter { !hideCompletedToday || !evDone(it) }
        val n3Evs      = vm.next3WeeksEvents(ddays).filter { !hideCompletedToday || !evDone(it) }
        val weekTasks  = vm.thisWeekTasks(tasks).filter { taskTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        val weekCls    = vm.thisWeekChecklists(cls).filter { clTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        result.add(ListItem.Section(vm.todaySectionTitle()))
        if (todayTasks.isEmpty() && todayCls.isEmpty() && todayDDs.isEmpty() && todayEvs.isEmpty()) result.add(ListItem.Section("  없음", "empty_today"))
        else if (sort == SortOrder.BY_TYPE_ASC) {
            // BY_TYPE_ASC 오늘 섹션 전용: D-Day 먼저, 이후 할일+체크리스트 통합 시각순
            val now = java.time.LocalDateTime.now()
            val todayStr = DateUtil.today()

            // D-Day는 최상단 유지
            todayDDs.sortedWith(compareBy<com.done.app.model.DDayModel> { evKey(it) }.thenBy { it.id })
                .forEach { result.add(ListItem.DDay(it)) }

            // 할일+체크리스트 통합: 시각 지난 것(오늘 날짜 + 시각 초과) 먼저 → 나머지 시각순
            data class TodayItem(val dueTime: String?, val id: Long, val isTimedOverdue: Boolean, val item: Any)

            val combined = mutableListOf<TodayItem>()
            todayTasks.forEach { t ->
                // 오늘 마감이고 시각이 지난 것 판별 (날짜 자체가 과거인 건 제외)
                val timedOverdue = !t.dueDate.isNullOrBlank() && t.dueDate == todayStr &&
                        !t.dueTime.isNullOrBlank() && run {
                    val parts = t.dueTime!!.split(":")
                    val h = parts[0].toIntOrNull() ?: 0; val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    java.time.LocalDateTime.of(java.time.LocalDate.now(), java.time.LocalTime.of(h, m)).isBefore(now)
                }
                combined.add(TodayItem(t.dueTime, t.id, timedOverdue, t))
            }
            todayCls.forEach { c ->
                combined.add(TodayItem(c.dueTime, c.id, false, c))
            }
            // 일정: 시작시간 기준으로 할일과 함께 시각순 (시간 없으면 종일 → 맨 뒤)
            todayEvs.forEach { e -> combined.add(TodayItem(e.dispStartTime, e.id, false, e)) }

            // 정렬: 시각 지난 것 먼저, 그 안에서도 시각 오름차순 → 나머지 시각 오름차순(없으면 맨 뒤)
            val sorted = combined.sortedWith(
                compareByDescending<TodayItem> { it.isTimedOverdue }
                    .thenBy { if (it.dueTime.isNullOrBlank()) "99:99" else it.dueTime }
                    .thenBy { it.id }
            )
            sorted.forEach { ti ->
                when (val item = ti.item) {
                    is TaskModel -> result.add(ListItem.Task(item, isTimedOverdue = ti.isTimedOverdue))
                    is ChecklistModel -> addCl(item)
                    is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
                }
            }
        } else addSection(todayTasks, todayCls, todayDDs + todayEvs)
        // 오늘이 일요일이면 금주 섹션 숨김
        if (java.time.LocalDate.now().dayOfWeek != java.time.DayOfWeek.SUNDAY) {
            result.add(ListItem.Section(vm.thisWeekSectionTitle(), "week", collapseKey = "week"))
            if (weekTasks.isEmpty() && weekCls.isEmpty() && weekEvs.isEmpty()) result.add(ListItem.Section("  없음", "empty_week"))
            else if (sort == SortOrder.BY_TYPE_ASC) {
                val wMixed = (weekTasks.map { tdKey(it.dueDate, it.dueTime) to (it as Any) } +
                              weekCls.map   { tdKey(it.dueDate, it.dueTime) to (it as Any) } +
                              weekEvs.map   { evKey(it) to (it as Any) })
                    .sortedWith(compareBy({ it.first }, { idOfAny(it.second) }))
                wMixed.forEach { (_, item) -> addMixed(item) }
            } else addSection(weekTasks, weekCls, weekEvs)
        }

        // 차주 섹션
        val nextWeekTasks = vm.nextWeekTasks(tasks).filter { taskTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        val nextWeekCls   = vm.nextWeekChecklists(cls).filter { clTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        result.add(ListItem.Section(vm.nextWeekSectionTitle(), "nextweek", collapseKey = "nextweek"))
        if (nextWeekTasks.isEmpty() && nextWeekCls.isEmpty() && nextEvs.isEmpty()) result.add(ListItem.Section("  없음", "empty_nw"))
        else if (sort == SortOrder.BY_TYPE_ASC) {
            val nwMixed = (nextWeekTasks.map { tdKey(it.dueDate, it.dueTime) to (it as Any) } +
                           nextWeekCls.map   { tdKey(it.dueDate, it.dueTime) to (it as Any) } +
                           nextEvs.map       { evKey(it) to (it as Any) })
                .sortedWith(compareBy({ it.first }, { idOfAny(it.second) }))
            nwMixed.forEach { (_, item) -> addMixed(item) }
        } else addSection(nextWeekTasks, nextWeekCls, nextEvs)

        // 이후 3주간 섹션
        val n3wTasks = vm.next3WeeksTasks(tasks).filter { taskTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        val n3wCls   = vm.next3WeeksChecklists(cls).filter { clTopKey(it.id) != topKey && (!hideCompletedToday || !it.isDone) }
        result.add(ListItem.Section(vm.next3WeeksSectionTitle(), "n3w", collapseKey = "n3w"))
        if (n3wTasks.isEmpty() && n3wCls.isEmpty() && n3Evs.isEmpty()) result.add(ListItem.Section("  없음", "empty_n3w"))
        else if (sort == SortOrder.BY_TYPE_ASC) {
            val n3Mx = (n3wTasks.map { tdKey(it.dueDate, it.dueTime) to (it as Any) } +
                        n3wCls.map   { tdKey(it.dueDate, it.dueTime) to (it as Any) } +
                        n3Evs.map    { evKey(it) to (it as Any) })
                .sortedWith(compareBy({ it.first }, { idOfAny(it.second) }))
            n3Mx.forEach { (_, item) -> addMixed(item) }
        } else addSection(n3wTasks, n3wCls, n3Evs)

        // 최근 1주간 지연 (마감일 지났고 최근 7일 이내, 항상 미완료만)
        // BY_TYPE_ASC 시 오늘 날짜+시각만 지난 것은 오늘 섹션에서 처리 → 지연 섹션 제외
        val todayStr2 = DateUtil.today()
        val now2 = java.time.LocalDateTime.now()
        fun isTimedOverdueOnly(t: TaskModel): Boolean {
            if (sort != SortOrder.BY_TYPE_ASC) return false
            if (t.dueDate != todayStr2) return false
            if (t.dueTime.isNullOrBlank()) return false
            val parts = t.dueTime!!.split(":")
            val h = parts[0].toIntOrNull() ?: 0; val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            return java.time.LocalDateTime.of(java.time.LocalDate.now(), java.time.LocalTime.of(h, m)).isBefore(now2)
        }
        val overdueTasks = vm.overdueTasks(tasks).filter { taskTopKey(it.id) != topKey && !isTimedOverdueOnly(it) }
        val overdueCls   = vm.overdueChecklists(cls).filter { clTopKey(it.id) != topKey }
        result.add(ListItem.Section(vm.overdueSectionTitle(), "overdue", collapseKey = "overdue"))
        if (overdueTasks.isEmpty() && overdueCls.isEmpty()) result.add(ListItem.Section("  없음", "empty_overdue"))
        else addSection(overdueTasks, overdueCls)

        // 현지 일정: 기기 시간대와 시차가 있는 (현지) 일정 30일치를 현지 시각 순으로 (있을 때만)
        val localEvs = vm.localEvents(ddays).filter { !hideCompletedToday || !evDone(it) }
        if (localEvs.isNotEmpty()) {
            result.add(ListItem.Section(vm.localSectionTitle(), "local", collapseKey = "local"))
            localEvs.forEach { result.add(ListItem.DDay(it)) }
        }

        return applyTodayCollapse(result)
    }

    when (sort) {
        SortOrder.BY_TYPE -> {
            val today = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            val ddSorted = effectiveDdays.filter { it.dday >= today }.sortedBy { it.dday } +
                           ddays.filter { it.dday < today }.sortedByDescending { it.dday }
            if (ddSorted.isNotEmpty()) { result.addDDaySections(ddSorted) }
            effectiveCls.sortedWith(compareByDescending<com.done.app.model.ChecklistModel> { tdKey(it.dueDate, it.dueTime, "") }.thenBy { it.id }).let {
                if (it.isNotEmpty()) { result.add(ListItem.Section("체크리스트")); it.forEach { c -> addCl(c) } }
            }
            effectiveTasks.sortedWith(compareByDescending<com.done.app.model.TaskModel> { tdKey(it.dueDate, it.dueTime, "") }.thenBy { it.id }).let {
                if (it.isNotEmpty()) { result.add(ListItem.Section("할 일")); it.forEach { t -> result.add(makeTask(t)) } }
            }
        }
        SortOrder.BY_TYPE_ASC -> {
            val today = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            val ddSorted = effectiveDdays.filter { it.dday >= today }.sortedWith(compareBy<com.done.app.model.DDayModel> { it.dday }.thenBy { it.id }) +
                           effectiveDdays.filter { it.dday < today }.sortedWith(compareBy<com.done.app.model.DDayModel> { it.dday }.thenBy { it.id })
            if (ddSorted.isNotEmpty()) { result.addDDaySections(ddSorted) }
            effectiveCls.sortedWith(compareBy<com.done.app.model.ChecklistModel> { tdKey(it.dueDate, it.dueTime) }.thenBy { it.id }).let {
                if (it.isNotEmpty()) { result.add(ListItem.Section("체크리스트")); it.forEach { c -> addCl(c) } }
            }
            effectiveTasks.sortedWith(compareBy<com.done.app.model.TaskModel> { tdKey(it.dueDate, it.dueTime) }.thenBy { it.id }).let {
                if (it.isNotEmpty()) { result.add(ListItem.Section("할 일")); it.forEach { t -> result.add(makeTask(t)) } }
            }
        }
        SortOrder.ASC, SortOrder.DESC -> {
            val asc = sort == SortOrder.ASC
            val all: List<Pair<String?, Any>> = effectiveTasks.map { Pair(it.dueDate?.takeIf { d -> d.isNotBlank() }?.let { _ -> tdKey(it.dueDate, it.dueTime) }, it as Any) } +
                effectiveCls.map { Pair(it.dueDate?.takeIf { d -> d.isNotBlank() }?.let { _ -> tdKey(it.dueDate, it.dueTime) }, it as Any) } +
                effectiveDdays.map { Pair(it.dday, it as Any) }
            val withDue = all.filter { !it.first.isNullOrBlank() }
                .sortedWith { a, b -> if (asc) a.first!!.compareTo(b.first!!) else b.first!!.compareTo(a.first!!) }
            val noDue = all.filter { it.first.isNullOrBlank() }
            fun add(item: Any) = when (item) {
                is TaskModel -> result.add(ListItem.Task(item))
                is ChecklistModel -> addCl(item)
                is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
                else -> Unit
            }
            if (withDue.isNotEmpty()) { result.add(ListItem.Section("마감일 있음")); withDue.forEach { add(it.second) } }
            if (noDue.isNotEmpty()) { result.add(ListItem.Section("마감일 없음")); noDue.forEach { add(it.second) } }
        }
        SortOrder.BY_CATEGORY -> {
            val all: List<Pair<String, Any>> = effectiveTasks.map { Pair(it.category ?: "", it as Any) } +
                effectiveCls.map { Pair(it.category ?: "", it as Any) } +
                effectiveDdays.map { Pair(it.category ?: "", it as Any) }
            all.groupBy { it.first }.entries.sortedBy { if (it.key.isEmpty()) "￿" else it.key }
                .forEach { (cat, items) ->
                    result.add(ListItem.Section(if (cat.isEmpty()) "카테고리 없음" else cat))
                    items.forEach { (_, item) -> when (item) {
                        is TaskModel -> result.add(ListItem.Task(item))
                        is ChecklistModel -> addCl(item)
                        is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
                    }}
                }
        }
        SortOrder.BY_TITLE -> {
            val all = effectiveTasks.map { it.title to (it as Any) } +
                effectiveCls.map { it.title to (it as Any) } +
                effectiveDdays.map { it.title to (it as Any) }
            all.sortedBy { it.first.lowercase() }.let { sorted ->
                result.add(ListItem.Section("제목순"))
                sorted.forEach { (_, item) -> when (item) {
                    is TaskModel -> result.add(ListItem.Task(item))
                    is ChecklistModel -> addCl(item)
                    is com.done.app.model.DDayModel -> result.add(ListItem.DDay(item))
                }}
            }
        }
        SortOrder.BY_DONE_DATE -> {
            val today = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            val undone = (effectiveTasks.filter { !it.isDone }.map { it as Any } +
                          effectiveCls.filter   { !it.isDone }.map { it as Any } +
                          effectiveDdays.filter { it.dday >= today }.map { it as Any })
                .sortedBy { when (it) {
                    is TaskModel -> tdKey(it.dueDate, it.dueTime, "")
                    is ChecklistModel -> tdKey(it.dueDate, it.dueTime, "")
                    is com.done.app.model.DDayModel -> it.dday
                    else -> "" } }
            val done = (effectiveTasks.filter { it.isDone }.map { it as Any } +
                        effectiveCls.filter   { it.isDone }.map { it as Any } +
                        effectiveDdays.filter { it.dday < today }.map { it as Any })
                .sortedByDescending { when (it) {
                    is TaskModel -> it.completedAt ?: 0L
                    is ChecklistModel -> it.completedAt ?: 0L
                    is com.done.app.model.DDayModel -> it.pseudoCompletedAt()
                    else -> 0L } }
            if (undone.isNotEmpty()) {
                result.add(ListItem.Section("미완료"))
                undone.forEach { when (it) {
                    is TaskModel -> result.add(makeTask(it))
                    is ChecklistModel -> addCl(it)
                    is com.done.app.model.DDayModel -> result.add(ListItem.DDay(it))
                }}
            }
            if (done.isNotEmpty()) {
                result.add(ListItem.Section("완료"))
                done.forEach { when (it) {
                    is TaskModel -> result.add(makeTask(it))
                    is ChecklistModel -> addCl(it)
                    is com.done.app.model.DDayModel -> result.add(ListItem.DDay(it))
                }}
            }
        }
        SortOrder.BY_START_DATE -> {
            val all = (effectiveTasks.map { it as Any } + effectiveCls.map { it as Any })
                .sortedBy { when (it) {
                    is TaskModel -> it.startDate ?: it.dueDate ?: "9999-99-99"
                    is ChecklistModel -> it.startDate ?: it.dueDate ?: "9999-99-99"
                    else -> "9999-99-99"
                }} + effectiveDdays.map { it as Any }
            result.add(ListItem.Section("시작일 오름차순"))
            all.forEach { when (it) {
                is TaskModel -> result.add(makeTask(it))
                is ChecklistModel -> addCl(it)
                is com.done.app.model.DDayModel -> result.add(ListItem.DDay(it))
            }}
        }
    }
    // Top 항목을 result 맨 앞으로 삽입 (이미 result 안에 있으면 제거 후 재삽입)
    if (topKey.isNotBlank() && !isTodayMenu) {
        val topTask = tasks.find { taskTopKey(it.id) == topKey }
        val topCl   = cls.find   { clTopKey(it.id)   == topKey }
        when {
            topTask != null -> {
                // result에서 제거 후 맨 앞에 삽입
                result.removeAll { it is ListItem.Task && it.task.id == topTask.id }
                result.add(0, makeTask(topTask))
            }
            topCl != null -> {
                // 체크리스트: 기존 블록 제거 후 맨 앞에 재삽입
                val clId = topCl.id
                val keepIdx = result.indexOfFirst { it is ListItem.ClHeader && (it as ListItem.ClHeader).cl.id == clId }
                if (keepIdx >= 0) {
                    var endIdx = keepIdx + 1
                    while (endIdx < result.size && result[endIdx] !is ListItem.ClHeader &&
                           result[endIdx] !is ListItem.Task && result[endIdx] !is ListItem.DDay &&
                           result[endIdx] !is ListItem.Section) endIdx++
                    val block = result.subList(keepIdx, endIdx).toList()
                    repeat(endIdx - keepIdx) { result.removeAt(keepIdx) }
                    result.addAll(0, block)
                } else {
                    // result에 없으면 새로 추가
                    val tempResult = mutableListOf<ListItem>()
                    tempResult.add(makeClHeader(topCl))
                    if (expandedId == topCl.id) {
                        tempResult.add(ListItem.ClInfo(topCl))
                        expandedItems.forEach { tempResult.add(ListItem.ClSub(it)) }
                        tempResult.add(ListItem.ClEditButton(topCl))
                        tempResult.add(ListItem.ClAttachments(topCl))
                    }
                    result.addAll(0, tempResult)
                }
            }
        }
    }
    return result
}

// ── 메모 목록 행
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MemoRow(
    memo: MemoModel,
    isSelected: Boolean = false,
    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
    attachmentTick: Long = 0L,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val fmt = java.text.SimpleDateFormat("yy.MM.dd(E)", java.util.Locale.KOREAN)
    var hasAttach by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(memo.id, attachmentTick) {
        if (attachmentRepo != null)
            hasAttach = attachmentRepo.getByOwner("memo", memo.id).isNotEmpty()
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(if (isSelected) AppColors.selectedBg else AppColors.bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Edit, null, modifier = Modifier.size(13.dp),
            tint = if (isSelected) AppColors.primary else AppColors.textHint.copy(alpha = 0.5f))
        Spacer(Modifier.width(8.dp))
        if (memo.isLocked) Text("🔒 ", style = AppType.body, color = AppColors.textHint)
        Text(
            memo.preview,
            style = AppType.body,
            color = if (isSelected) AppColors.primary else AppColors.textPrimary,
            modifier = Modifier.weight(1f), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(6.dp))
        if (hasAttach) {
            Icon(Icons.Default.AttachFile, null, modifier = Modifier.size(11.dp),
                tint = AppColors.textHint)
            Spacer(Modifier.width(4.dp))
        }
        Box(modifier = Modifier
            .background(AppColors.surfaceElevated, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text(fmt.format(java.util.Date(memo.updatedAt)),
                style = AppType.badge, color = AppColors.textHint)
        }
    }
}

// ── 메모 편집 다이얼로그
@Composable
fun MemoEditorDialog(
    memo: MemoModel?,
    categories: List<String>,
    initialEditMode: Boolean,
    pendingId: Long = System.currentTimeMillis(),
    attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
    dropbox: com.done.app.data.DesktopDropboxService? = null,
    onAttachmentChanged: (() -> Unit)? = null,
    onSave: (body: String, category: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var body     by remember { mutableStateOf(memo?.body ?: "") }
    var selCat   by remember { mutableStateOf(memo?.category) }
    var editMode by remember { mutableStateOf(initialEditMode) }
    val dtFmt    = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())

    var commitDeletes: (suspend () -> Unit)? = null
    var discardAdds:   (suspend () -> Unit)? = null

    // 기존 메모면 memo.id, 신규면 pendingId 사용
    val ownerId = memo?.id ?: pendingId

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (memo == null) "메모 추가" else "메모", style = AppType.title,
                    modifier = Modifier.weight(1f))
                if (memo != null) {
                    IconButton(onClick = { editMode = !editMode }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, "편집",
                            modifier = Modifier.size(16.dp),
                            tint = if (editMode) AppColors.primary else AppColors.textHint)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, "삭제",
                            modifier = Modifier.size(16.dp), tint = AppColors.danger)
                    }
                }
            }
        },
        text = {
            Column {
                // 본문 - 편집모드: TextField, 읽기모드: 스크롤 가능한 Text
                if (editMode) {
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        modifier = Modifier.fillMaxWidth().height(330.dp),
                        enabled = true,
                        placeholder = { Text("메모 내용", style = AppType.body, color = AppColors.textHint) },
                        textStyle = AppType.body.copy(color = AppColors.textPrimary),
                        maxLines = Int.MAX_VALUE,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor   = AppColors.primary,
                            unfocusedBorderColor = AppColors.border,
                        )
                    )
                } else {
                    val readScroll = androidx.compose.foundation.rememberScrollState()
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .height(330.dp)
                        .border(1.dp, AppColors.border, RoundedCornerShape(4.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = body.ifBlank { "" },
                            style = AppType.body.copy(color = AppColors.textPrimary),
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(readScroll)
                        )
                        VerticalScrollbar(
                            adapter = rememberScrollbarAdapter(readScroll),
                            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("카테고리", style = AppType.caption, color = AppColors.textHint,
                        modifier = Modifier.width(64.dp))
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        Row(modifier = Modifier
                            .background(AppColors.surfaceElevated, RoundedCornerShape(6.dp))
                            .clickable(enabled = editMode) { if (editMode) expanded = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(selCat ?: "없음", style = AppType.body,
                                color = if (selCat != null) AppColors.textPrimary else AppColors.textHint)
                            Spacer(Modifier.width(6.dp))
                            Text("▼", style = AppType.caption, color = AppColors.textHint)
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(text = { Text("없음", style = AppType.body) },
                                onClick = { selCat = null; expanded = false })
                            categories.forEach { cat ->
                                DropdownMenuItem(text = { Text(cat, style = AppType.body) },
                                    onClick = { selCat = cat; expanded = false })
                            }
                        }
                    }
                }
                if (attachmentRepo != null) {
                    Spacer(Modifier.height(12.dp))
                    AttachmentSection(
                        ownerType = "memo",
                        ownerId = ownerId,
                        attachmentRepo = attachmentRepo,
                        dropbox = dropbox,
                        enabled = editMode,
                        onAttachmentChanged = onAttachmentChanged,
                        onCommitDeletesRef = { commitDeletes = it },
                        onDiscardAddsRef   = { discardAdds = it }
                    )
                }
                if (memo != null) {
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Text("생성일  ", style = AppType.caption, color = AppColors.textHint)
                        Text(dtFmt.format(java.util.Date(memo.createdAt)),
                            style = AppType.caption, color = AppColors.textSecondary)
                    }
                    Spacer(Modifier.height(2.dp))
                    Row {
                        Text("수정일  ", style = AppType.caption, color = AppColors.textHint)
                        Text(dtFmt.format(java.util.Date(memo.updatedAt)),
                            style = AppType.caption, color = AppColors.textSecondary)
                    }
                }
            }
        },
                confirmButton = {
            val scope = rememberCoroutineScope()
            if (editMode) {
                TextButton(onClick = {
                    if (body.isNotBlank()) {
                        scope.launch {
                            commitDeletes?.invoke()
                            onSave(body.trim(), selCat)
                            onAttachmentChanged?.invoke()
                        }
                    }
                }) { Text("저장", color = AppColors.primary, fontWeight = FontWeight.SemiBold) }
            }
        },
        dismissButton = {
            val scope = rememberCoroutineScope()
            TextButton(onClick = {
                scope.launch { discardAdds?.invoke() }
                onDismiss()
            }) { Text("취소", color = AppColors.textHint) }
        }
    )
}


// ── 주간운동 하위항목 메모 선택 다이얼로그 (요일/운동종류/분량/단위)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseMemoDialog(initial: String?, weekDate: String? = null, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val days  = listOf("월", "화", "수", "목", "금", "토", "일")
    val kinds = listOf("등산", "걷기", "러닝머신", "실내자전거", "자전거", "MTB", "골프", "근력", "직접입력")
    val units = listOf("Km", "시간", "분", "회", "없음")

    // 기존 메모 파싱: "26.11.08(일)·자전거·20Km" 또는 옛 형식 "월·등산·5.5Km" (단위 생략 가능)
    val parsed = initial?.let {
        Regex("""^(?:\d{2}\.\d{1,2}\.\d{1,2}\()?(월|화|수|목|금|토|일)\)?[· ](.+?)(?:[· ](\d+(?:\.\d+)?)(Km|시간|분|회)?)?$""").find(it)
    }
    // 요일 기본값은 오늘 요일. 날짜는 이 체크리스트가 속한 주(월~일)에서 고른 요일의 날짜
    val today = java.time.LocalDate.now()
    var day    by remember { mutableStateOf(parsed?.groupValues?.get(1) ?: DateUtil.koDow(today)) }
    val weekMonday = remember(weekDate) {
        val base = weekDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: today
        base.minusDays((base.dayOfWeek.value - 1).toLong())
    }
    fun dateLabel(d: String): String = d   // 메모 형식: 요일·운동·거리 (날짜 없음)
    val parsedKind = parsed?.groupValues?.get(2)
    var kind   by remember { mutableStateOf(
        if (parsedKind != null && parsedKind in kinds) parsedKind else if (parsedKind != null) "직접입력" else "걷기") }
    var customKind by remember { mutableStateOf(if (parsedKind != null && parsedKind !in kinds) parsedKind else "") }
    var amountText by remember { mutableStateOf(parsed?.groupValues?.get(3) ?: "") }
    var unit   by remember { mutableStateOf(
        parsed?.let { if (it.groupValues[3].isBlank()) "없음" else it.groupValues[4].ifBlank { "없음" } } ?: "Km") }

    fun fmtAmount(t: String): String {
        val v = t.toDoubleOrNull() ?: return t
        return if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("운동 기록", style = AppType.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp),
                   modifier = Modifier.width(300.dp)) {
                Text("요일", style = AppType.label)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    days.forEach { d ->
                        val sel = day == d
                        Box(modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) AppColors.primary else AppColors.surfaceElevated)
                            .clickable { day = d }
                            .padding(horizontal = 8.dp, vertical = 5.dp)) {
                            Text(d, style = AppType.caption,
                                color = if (sel) Color.White else AppColors.textSecondary)
                        }
                    }
                }
                Text("운동종류", style = AppType.label)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    kinds.forEach { k ->
                        val sel = kind == k
                        Box(modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) AppColors.primary else AppColors.surfaceElevated)
                            .clickable { kind = k }
                            .padding(horizontal = 8.dp, vertical = 5.dp)) {
                            Text(k, style = AppType.caption,
                                color = if (sel) Color.White else AppColors.textSecondary)
                        }
                    }
                }
                if (kind == "직접입력") {
                    OutlinedTextField(value = customKind,
                        onValueChange = { if (it.length <= 10) customKind = it },
                        placeholder = { Text("운동 이름 (최대 10자)", style = AppType.caption, color = AppColors.textHint) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        textStyle = AppType.body, shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
                }
                Text("운동량", style = AppType.label)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { t ->
                            if (t.length <= 6 && t.matches(Regex("""\d*\.?\d*"""))) amountText = t
                        },
                        modifier = Modifier.width(80.dp), singleLine = true,
                        textStyle = AppType.body, shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
                    units.forEach { u ->
                        val sel = unit == u
                        Box(modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) AppColors.primary else AppColors.surfaceElevated)
                            .clickable { unit = u }
                            .padding(horizontal = 10.dp, vertical = 5.dp)) {
                            Text(u, style = AppType.caption,
                                color = if (sel) Color.White else AppColors.textSecondary)
                        }
                    }
                }
                val kindPart = if (kind == "직접입력") customKind.ifBlank { "?" } else kind
                val amountPart = if (unit == "없음" || amountText.toDoubleOrNull() == null) ""
                                 else "·${fmtAmount(amountText)}${if (unit == "없음") "" else unit}"
                Text("미리보기: ${dateLabel(day)}·$kindPart$amountPart", style = AppType.caption, color = AppColors.textHint)
            }
        },
        confirmButton = {
            Button(onClick = {
                val kindText = if (kind == "직접입력") customKind.trim() else kind
                if (kindText.isNotBlank()) {
                    val amountPart = if (unit == "없음" || amountText.toDoubleOrNull() == null) ""
                                     else "·${fmtAmount(amountText)}$unit"
                    onSave("${dateLabel(day)}·$kindText$amountPart")
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = AppColors.primary)) {
                Text("저장", color = Color.White)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSave("") }) { Text("초기화", color = AppColors.danger) }
                TextButton(onClick = onDismiss) { Text("취소") }
            }
        }
    )
}


/** 오늘 메뉴 상단의 구글 캘린더 일정 가져오기 버튼 + 결과 표시 (몇 초 뒤 사라짐) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GcalImportButton(ddayRepo: com.done.app.data.DesktopDDayRepository,
                             syncManager: com.done.app.data.DesktopSyncManager?) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(msg) { if (msg != null && !busy) { kotlinx.coroutines.delay(4000); msg = null } }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 3.dp)) {
        TooltipArea(tooltip = {
            Surface(shape = RoundedCornerShape(4.dp), color = AppColors.surfaceElevated, shadowElevation = 2.dp) {
                Text("구글 캘린더 일정 가져오기 (오늘~3주간)", style = AppType.caption,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }) {
            Box(Modifier.size(22.dp).clip(RoundedCornerShape(4.dp))
                .clickable(enabled = !busy) {
                    val svc = com.done.app.data.GoogleCalendar.service
                    if (!svc.isConnected) { msg = "설정에서 구글 캘린더를 먼저 연결해주세요"; return@clickable }
                    busy = true; msg = "가져오는 중…"
                    scope.launch {
                        // 다른 기기에서 이미 가져온 일정과 겹치지 않도록 먼저 내려받기
                        runCatching { syncManager?.syncFromDropbox() }
                        val r = com.done.app.data.GoogleCalendar.importEvents(ddayRepo)
                        busy = false
                        msg = r.fold(
                            onSuccess = { res ->
                                if (res.added + res.updated > 0) syncManager?.notifyChanged()
                                when {
                                    res.total == 0 -> "가져올 일정이 없어요"
                                    res.added + res.updated == 0 -> "새로 가져올 일정이 없어요 (${res.total}건 확인)"
                                    else -> "추가 ${res.added}건 · 변경 ${res.updated}건"
                                } + (if (res.dupes > 0) " · 구글 쪽 중복 ${res.dupes}건 제외" else "")
                            },
                            onFailure = { it.message ?: "가져오기 실패" })
                    }
                },
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.CloudDownload, contentDescription = "구글 캘린더 일정 가져오기",
                    tint = if (busy) AppColors.textHint else AppColors.primary, modifier = Modifier.size(16.dp))
            }
        }
        msg?.let {
            Spacer(Modifier.width(6.dp))
            Text(it, style = AppType.caption, color = AppColors.textSecondary)
        }
    }
}


// ── 오늘 메뉴 섹션 접기 (금주/차주/3주간/지연/현지) — 접힘 상태는 설정에 저장해 다음 실행에도 유지
object TodayCollapse {
    private val prefs = java.util.prefs.Preferences.userRoot().node("com/done/todomgr/ui")
    private const val KEY = "todayCollapsed"
    var collapsed by androidx.compose.runtime.mutableStateOf(
        prefs.get(KEY, "").split(",").filter { it.isNotBlank() }.toSet())
        private set
    fun isCollapsed(k: String) = k in collapsed
    fun toggle(k: String) {
        collapsed = if (k in collapsed) collapsed - k else collapsed + k
        runCatching { prefs.put(KEY, collapsed.joinToString(",")); prefs.flush() }
    }
}

/** 접힌 섹션의 항목은 빼고, 헤더에 접힘 여부·항목 수(체크리스트 하위 행 제외)를 담음 */
internal fun applyTodayCollapse(list: List<ListItem>): List<ListItem> {
    val out = mutableListOf<ListItem>()
    var i = 0
    while (i < list.size) {
        val it0 = list[i]
        if (it0 is ListItem.Section && it0.collapseKey != null) {
            // 다음 "진짜" 섹션 헤더까지가 이 섹션 (빈 표시 "없음" 은 섹션 내용으로 취급)
            var j = i + 1
            while (j < list.size && !(list[j] is ListItem.Section && !(list[j] as ListItem.Section).keyId.startsWith("empty_"))) j++
            val body = list.subList(i + 1, j)
            val cnt = body.count { it is ListItem.Task || it is ListItem.ClHeader || it is ListItem.DDay || it is ListItem.Memo }
            val c = TodayCollapse.isCollapsed(it0.collapseKey)
            out.add(it0.copy(collapsed = c, count = cnt))
            if (!c) out.addAll(body)
            i = j
        } else { out.add(it0); i++ }
    }
    return out
}

/**
 * 카테고리 고르기 창 — 기존 카테고리 / 카테고리 해제 / 새 카테고리(6자)
 * onPick(null) = 해제
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryPickDialog(title: String, categories: List<String>, onDismiss: () -> Unit, onPick: (String?) -> Unit,
                       exclude: String? = null) {
    var sel by remember { mutableStateOf<String?>(null) }   // "" = 해제
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = AppType.title) },
        text = {
            Column(Modifier.width(320.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (categories.filter { it != exclude } + listOf("")).forEach { c ->
                        val on = sel == c && newName.isBlank()
                        Box(Modifier.clip(RoundedCornerShape(14.dp))
                            .background(if (on) AppColors.primary else AppColors.surface)
                            .border(1.dp, if (on) AppColors.primary else AppColors.border, RoundedCornerShape(14.dp))
                            .clickable { sel = c; newName = "" }
                            .padding(horizontal = 12.dp, vertical = 5.dp)) {
                            Text(if (c.isEmpty()) "카테고리 해제" else c, style = AppType.caption,
                                color = if (on) Color.White else if (c.isEmpty()) AppColors.textSecondary else AppColors.textPrimary)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("새 카테고리", style = AppType.label, color = AppColors.textHint)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(32.dp)
                    .background(AppColors.surface, RoundedCornerShape(6.dp))
                    .border(1.dp, AppColors.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = newName, onValueChange = { newName = it.take(6) }, singleLine = true,
                        textStyle = AppType.caption.copy(color = AppColors.textPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.primary),
                        modifier = Modifier.fillMaxWidth())
                    if (newName.isEmpty()) Text("이름 입력 (6자 이내)", style = AppType.caption, color = AppColors.textHint)
                }
            }
        },
        confirmButton = {
            val ready = newName.isNotBlank() || sel != null
            Button(onClick = {
                when {
                    newName.isNotBlank() -> onPick(newName.trim())
                    sel == "" -> onPick(null)
                    sel != null -> onPick(sel)
                }
            }, enabled = ready) { Text("변경", style = AppType.caption) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", style = AppType.caption) } }
    )
}

/** 정렬 키: 날짜 + 시각 (같은 날이면 오전 8시 → 오후 1시 순, 시각 없는 건 그날 맨 뒤) */
private fun tdKey(d: String?, t: String?, noDate: String = "9999-99-99"): String =
    if (d.isNullOrBlank()) noDate else d + " " + (t?.takeIf { it.isNotBlank() }?.padStart(5, '0') ?: "99:99")

/** 일정은 시작일+시작시각, D-Day 는 날짜만 */
private fun evKey(e: com.done.app.model.DDayModel, noDate: String = "9999-99-99"): String =
    if (e.isEvent) tdKey(e.dispStart, e.dispStartTime, noDate)
    else e.dday.takeIf { it.isNotBlank() } ?: noDate
