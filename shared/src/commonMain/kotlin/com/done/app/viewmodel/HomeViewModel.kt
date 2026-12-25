package com.done.app.viewmodel

import com.done.app.model.*
import com.done.app.repository.CategoryRepository
import com.done.app.repository.ChecklistRepository
import com.done.app.repository.DDayRepository
import com.done.app.repository.MemoRepository
import com.done.app.repository.TaskRepository
import com.done.app.util.DateUtil
import com.done.app.util.RepeatSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class HomeTab { ALL, DONE, UNDONE }
enum class SortOrder { BY_TYPE, BY_TYPE_ASC, ASC, DESC, BY_CATEGORY, BY_TITLE, BY_DONE_DATE, BY_START_DATE }

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val taskRepo: TaskRepository,
    private val checklistRepo: ChecklistRepository,
    private val ddayRepo: DDayRepository,
    private val categoryRepo: CategoryRepository,
    private val repeatSettings: RepeatSettingsStore? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val memoRepo: MemoRepository? = null
) {
    private val _tab         = MutableStateFlow(HomeTab.ALL)
    private val _category    = MutableStateFlow<String?>(null)
    private val _sortOrder   = MutableStateFlow(SortOrder.BY_TYPE)
    private val _expandedId  = MutableStateFlow<Long?>(null)
    private val _selected    = MutableStateFlow<Set<String>>(emptySet())
    private val _filterDate  = MutableStateFlow<String?>(null)
    private val _isTodayMenu = MutableStateFlow(true)
    private val _viewRange   = MutableStateFlow("prev_next")
    private val _isMemoMenu         = MutableStateFlow(false)
    private val _isCategoryUnassigned = MutableStateFlow(false)

    val currentTab:       StateFlow<HomeTab>     = _tab
    val selectedCategory: StateFlow<String?>     = _category
    val sortOrder:        StateFlow<SortOrder>   = _sortOrder
    val expandedId:       StateFlow<Long?>       = _expandedId
    val selected:         StateFlow<Set<String>> = _selected
    val filterDate:       StateFlow<String?>     = _filterDate
    val isTodayMenu:      StateFlow<Boolean>     = _isTodayMenu
    val viewRange:        StateFlow<String>      = _viewRange
    val isMemoMenu:       StateFlow<Boolean>     = _isMemoMenu
    val isCategoryUnassigned: StateFlow<Boolean> = _isCategoryUnassigned

    // 메모 StateFlow
    val memos: StateFlow<List<MemoModel>> = memoRepo?.getAllFlow()
        ?.stateIn(scope, SharingStarted.Eagerly, emptyList())
        ?: MutableStateFlow(emptyList())

    // 통계 목록에서 넘어온 항목 필터 (해제하면 통계 화면으로 복귀)
    private val _statsFilter = MutableStateFlow<com.done.app.util.StatsListFilter?>(null)
    val statsFilter: StateFlow<com.done.app.util.StatsListFilter?> = _statsFilter
    fun setStatsFilter(f: com.done.app.util.StatsListFilter) {
        _isMemoMenu.value = false; _isTodayMenu.value = false; _isCategoryUnassigned.value = false
        _category.value = null; _filterDate.value = null; _tab.value = HomeTab.ALL
        _selected.value = emptySet()
        _statsFilter.value = f
    }
    fun clearStatsFilter() { _statsFilter.value = null }

    fun activateMemoMenu() {
        _statsFilter.value = null
        _isMemoMenu.value = true; _isTodayMenu.value = false
        _isCategoryUnassigned.value = false; _category.value = null; _filterDate.value = null
        _tab.value = HomeTab.ALL
        resetHideCompleted()
    }
    fun deactivateMemoMenu() { _isMemoMenu.value = false }

    fun activateCategoryUnassigned() {
        _statsFilter.value = null
        _isCategoryUnassigned.value = true; _isTodayMenu.value = false
        _isMemoMenu.value = false; _category.value = null; _filterDate.value = null
        _tab.value = HomeTab.ALL
        resetHideCompleted()
    }
    fun deactivateCategoryUnassigned() { _isCategoryUnassigned.value = false }

    fun setCategory(c: String?)     {
        if (c != null) _statsFilter.value = null
        _category.value = c
        if (c != null) resetHideCompleted()  // 카테고리 전환 시 리셋
    }
    fun setTab(t: HomeTab)          { _statsFilter.value = null; _tab.value = t; _selected.value = emptySet(); resetHideCompleted() }

    fun filteredMemos(searchQ: String = ""): List<MemoModel> {
        val all = memos.value
        val cat = _category.value
        val unassigned = _isCategoryUnassigned.value
        val list = when {
            unassigned -> all.filter { it.category == null }
            cat != null -> all.filter { it.category == cat }
            else -> all
        }
        val filtered = if (searchQ.isBlank()) list
            else list.filter { it.body.lowercase().contains(searchQ.lowercase()) }
        // 메모 정렬: 수정일↓(기본), 카테고리, 제목
        return when (_sortOrder.value) {
            SortOrder.BY_CATEGORY  -> filtered.sortedBy { it.category ?: "\uFFFF" }
            SortOrder.BY_TITLE     -> filtered.sortedBy { it.body.lowercase() }
            else                   -> filtered.sortedByDescending { it.updatedAt }  // BY_DONE_DATE = 수정일↓
        }
    }

    fun insertMemo(body: String, category: String?, id: Long = System.currentTimeMillis()) = scope.launch {
        memoRepo?.insert(MemoModel(id = id, body = body, category = category,
            createdAt = id, updatedAt = id))
    }
    fun updateMemo(memo: MemoModel, body: String, category: String?) = scope.launch {
        memoRepo?.update(memo.copy(body = body, category = category))
    }
    fun deleteMemo(id: Long) = scope.launch {
        memoRepo?.getById(id)?.let { trashSink?.memos(listOf(it)) }
        memoRepo?.deleteById(id)
    }

    // 첨부파일 저장 완료 후 클립 아이콘 즉시 갱신용 tick
    private val _attachmentTick = MutableStateFlow(0L)
    val attachmentTick: StateFlow<Long> = _attachmentTick
    fun notifyAttachmentChanged() { _attachmentTick.value = System.currentTimeMillis() }

    fun copyMemo(memo: MemoModel) = scope.launch {
        val now = System.currentTimeMillis()
        memoRepo?.insert(memo.copy(id = now, createdAt = now, updatedAt = now))
    }

    val categories: StateFlow<List<String>> = categoryRepo.getAllFlow()
        .map { it.map { c -> c.name } }
        .stateIn(scope, SharingStarted.Lazily, emptyList())

    val tasks: StateFlow<List<TaskModel>> = _tab.flatMapLatest { tab ->
        taskRepo.getAllFlow().map { list ->
            when (tab) {
                HomeTab.ALL    -> list
                HomeTab.DONE   -> list.filter { it.isDone }
                HomeTab.UNDONE -> list.filter { !it.isDone }
            }
        }
    }.stateIn(scope, SharingStarted.Lazily, emptyList())

    // 탭 필터 없는 전체 데이터 (미지정/카테고리별 카운트용)
    val rawTasks: StateFlow<List<TaskModel>> = taskRepo.getAllFlow()
        .stateIn(scope, SharingStarted.Lazily, emptyList())
    val rawChecklists: StateFlow<List<ChecklistModel>> = checklistRepo.getAllFlow()
        .stateIn(scope, SharingStarted.Lazily, emptyList())
    val rawDdays: StateFlow<List<DDayModel>> = ddayRepo.getAllFlow()
        .stateIn(scope, SharingStarted.Lazily, emptyList())

    val ddays: StateFlow<List<DDayModel>> = _tab.flatMapLatest { tab ->
        ddayRepo.getAllFlow().map { list ->
            val today = java.time.LocalDate.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            when (tab) {
                HomeTab.ALL    -> list
                HomeTab.DONE   -> list.filter { it.dday < today }   // D-0 포함 오늘 이후는 미완료
                HomeTab.UNDONE -> list.filter { it.dday >= today }  // D-0 포함 오늘 이후 = 미완료
            }
        }
    }.stateIn(scope, SharingStarted.Lazily, emptyList())

    val checklists: StateFlow<List<ChecklistModel>> = _tab.flatMapLatest { tab ->
        checklistRepo.getAllFlow().map { list ->
            when (tab) {
                HomeTab.ALL    -> list
                HomeTab.DONE   -> list.filter { it.isDone }
                HomeTab.UNDONE -> list.filter { !it.isDone }
            }
        }
    }.stateIn(scope, SharingStarted.Lazily, emptyList())

    val expandedItems: StateFlow<List<ChecklistItemModel>> = _expandedId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else checklistRepo.getItemsFlow(id)
    }.stateIn(scope, SharingStarted.Lazily, emptyList())

    // 체크리스트별 항목 수 캐시 (expand 없이도 표시)
    private val _itemCounts = MutableStateFlow<Map<Long, Pair<Int,Int>>>(emptyMap())
    val itemCounts: StateFlow<Map<Long, Pair<Int,Int>>> = _itemCounts

    init {
        // checklists 또는 하위항목 변경 시 즉시 갱신 (체크해도 바로 반영)
        scope.launch {
            combine(
                checklists,
                checklistRepo.getAllItemsFlow()
            ) { cls, allItems ->
                val grouped = allItems.groupBy { it.checklistId }
                cls.associate { cl ->
                    val items = grouped[cl.id] ?: emptyList()
                    cl.id to Pair(items.count { it.isDone }, items.size)
                }
            }.collectLatest { map ->
                _itemCounts.value = map
            }
        }
    }

    fun setViewRange(r: String)     { _viewRange.value = r }

    // isTodayMenu를 filterDate보다 먼저 설정해서 배너 깜빡임 방지
    fun setTodayMenu(v: Boolean)    { _isTodayMenu.value = v }
    fun setFilterDate(d: String?)   { if (d != null) _statsFilter.value = null; _filterDate.value = d }
    fun clearFilterDate()           { _filterDate.value = null }

    fun activateTodayMenu() {
        _statsFilter.value = null
        _isMemoMenu.value = false; _isCategoryUnassigned.value = false
        _isTodayMenu.value = true
        _filterDate.value = DateUtil.today()
        _category.value = null
        _tab.value = HomeTab.ALL
        resetHideCompleted()
    }
    fun deactivateTodayMenu() {
        _statsFilter.value = null
        _isTodayMenu.value = false
        _isMemoMenu.value = false; _isCategoryUnassigned.value = false
        _filterDate.value = null
        resetHideCompleted()
    }

    fun toggleSort() {
        if (_isMemoMenu.value) {
            // 메모 전용: 수정일↓ → 카테고리 → 제목 → 수정일↓
            _sortOrder.value = when (_sortOrder.value) {
                SortOrder.BY_DONE_DATE -> SortOrder.BY_CATEGORY
                SortOrder.BY_CATEGORY  -> SortOrder.BY_TITLE
                else                   -> SortOrder.BY_DONE_DATE
            }
            return
        }
        _sortOrder.value = when (_sortOrder.value) {
            SortOrder.BY_TYPE       -> SortOrder.BY_TYPE_ASC
            SortOrder.BY_TYPE_ASC   -> SortOrder.DESC
            SortOrder.DESC          -> SortOrder.ASC
            SortOrder.ASC           -> SortOrder.BY_START_DATE
            SortOrder.BY_START_DATE -> SortOrder.BY_DONE_DATE
            SortOrder.BY_DONE_DATE  -> SortOrder.BY_CATEGORY
            SortOrder.BY_CATEGORY   -> SortOrder.BY_TITLE
            SortOrder.BY_TITLE      -> SortOrder.BY_TYPE
        }
    }

    fun setSortOrder(s: SortOrder) { _sortOrder.value = s }
    fun toggleExpand(id: Long) { _expandedId.value = if (_expandedId.value == id) null else id }
    fun collapseAll() { _expandedId.value = null }

    // ── 검색
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery
    fun setSearchQuery(q: String) { _searchQuery.value = q }
    fun clearSearch() { _searchQuery.value = "" }

    fun taskKey(id: Long) = "T:$id"
    fun clKey(id: Long)   = "C:$id"
    fun memoKey(id: Long) = "M:$id"
    fun toggleSelectTask(id: Long) = toggleKey(taskKey(id))
    fun toggleSelectCl(id: Long)   = toggleKey(clKey(id))
    fun toggleSelectMemo(id: Long) = toggleKey(memoKey(id))
    private fun toggleKey(key: String) {
        _selected.value = _selected.value.toMutableSet().apply {
            if (contains(key)) remove(key) else add(key)
        }
    }
    fun isTaskSelected(id: Long) = _selected.value.contains(taskKey(id))
    fun isClSelected(id: Long)   = _selected.value.contains(clKey(id))
    fun clearSelection() { _selected.value = emptySet() }
    fun hasSelection()   = _selected.value.isNotEmpty()

    // 기본보기 범위 필터 (전월-익월: 전달 1일 ~ 다음달 말일)
    private fun inViewRange(date: String?): Boolean {
        // all = 전체, this_year = 올해만, 그 외 = 전월1일~익월말 (날짜 없는 항목은 항상 포함)
        return com.done.app.util.StatsCalc.inRange(date, com.done.app.util.StatsCalc.range(_viewRange.value))
    }

    fun filteredDDays(all: List<DDayModel>): List<DDayModel> {
        _statsFilter.value?.let { f -> return all.filter { it.id in f.ddayIds } }
        // D-Day는 viewRange 예외 (날짜와 무관하게 전체 표시)
        // 탭 필터는 ddays Flow에서 이미 적용됨
        var list = all
        val date = _filterDate.value
        if (date != null && !_isTodayMenu.value) list = list.filter { (if (it.isEvent) it.dispStart else it.dday) == date }
        val cat = _category.value
        if (cat != null) list = list.filter { it.category == cat }
        return list
    }

    // D-Day 오늘 섹션 (오늘 이후 미완료 전부, 마감일순)
    fun todayDDays(all: List<DDayModel>): List<DDayModel> {
        val today = DateUtil.today()
        val cat = _category.value
        // D-Day날이 오늘이거나 아직 안 지난(미래) 것 전부 오늘 섹션에 표시
        return all.filter { !it.isEvent && it.dispEnd >= today && (cat == null || it.category == cat) }
            .sortedBy { it.dday }
    }

    fun thisWeekDDays(all: List<DDayModel>): List<DDayModel> {
        val (start, end) = thisWeekRange()
        val cat = _category.value
        return all.filter { !it.isEvent && it.dday > start && it.dday <= end && (cat == null || it.category == cat) }
            .sortedBy { it.dday }
    }

    fun nextWeekDDays(all: List<DDayModel>): List<DDayModel> {
        val (start, end) = nextWeekRange()
        val cat = _category.value
        return all.filter { !it.isEvent && it.dday > start && it.dday <= end && (cat == null || it.category == cat) }
            .sortedBy { it.dday }
    }

    fun next3WeeksDDays(all: List<DDayModel>): List<DDayModel> {
        val (start, end) = next3WeeksRange()
        val cat = _category.value
        return all.filter { !it.isEvent && it.dday > start && it.dday <= end && (cat == null || it.category == cat) }
            .sortedBy { it.dday }
    }

    // ── 일정(이벤트): 유효일 = max(시작일, 오늘). 진행 중인 일정은 오늘 섹션, 이후는 시작일 기준 금주/차주/이후 3주간
    private fun eventEff(e: DDayModel, today: String) = if (e.dispStart > today) e.dispStart else today
    private fun eventsIn(all: List<DDayModel>, pred: (String) -> Boolean): List<DDayModel> {
        val today = DateUtil.today(); val cat = _category.value
        // 기기 시간대와 시차가 있는 (현지) 일정은 "현지 일정" 섹션에서 따로 보여 줌
        return all.filter { it.isEvent && !it.isAwayZone && it.dispEnd >= today && (cat == null || it.category == cat) && pred(eventEff(it, today)) }
            .sortedWith(compareBy<DDayModel> { eventEff(it, today) }.thenBy { it.dispStartTime ?: "99:99" }.thenBy { it.id })
    }
    /** 오늘 메뉴 "현지 일정" 섹션: 기기 시간대와 시차가 있는 (현지) 일정, 오늘부터 30일, 현지 날짜·시각 순 */
    fun localEvents(all: List<DDayModel>): List<DDayModel> {
        val today = DateUtil.today(); val cat = _category.value
        val until = runCatching { java.time.LocalDate.parse(today).plusDays(30).toString() }.getOrDefault("9999-99-99")
        return all.filter { it.isEvent && it.isAwayZone && it.dispEnd >= today && it.dispStart <= until && (cat == null || it.category == cat) }
            .sortedWith(compareBy<DDayModel> { it.dispStart }.thenBy { it.dispStartTime ?: "99:99" }.thenBy { it.id })
    }
    fun localSectionTitle(): String = "현지 일정 (30일)"
    fun todayEvents(all: List<DDayModel>): List<DDayModel> { val t = DateUtil.today(); return eventsIn(all) { it == t } }
    fun thisWeekEvents(all: List<DDayModel>): List<DDayModel> { val (a, b) = thisWeekRange(); return eventsIn(all) { it > a && it <= b } }
    fun nextWeekEvents(all: List<DDayModel>): List<DDayModel> { val (a, b) = nextWeekRange(); return eventsIn(all) { it > a && it <= b } }
    fun next3WeeksEvents(all: List<DDayModel>): List<DDayModel> { val (a, b) = next3WeeksRange(); return eventsIn(all) { it > a && it <= b } }

    fun toggleSelectDDay(id: Long) {
        _selected.value = _selected.value.toMutableSet().apply {
            val key = "dday:$id"
            if (!add(key)) remove(key)
        }
    }
    fun ddayKey(id: Long) = "dday:$id"

    fun filteredTasks(all: List<TaskModel>): List<TaskModel> {
        _statsFilter.value?.let { f -> return all.filter { it.id in f.taskIds } }
        val date = _filterDate.value
        var list = if (date != null && !_isTodayMenu.value) all
                   else all.filter { inViewRange(it.dueDate) }
        if (date != null && !_isTodayMenu.value) list = list.filter {
            it.dueDate == date || it.startDate == date
        }
        val cat = _category.value ?: return list
        return list.filter { it.category == cat }
    }
    fun filteredChecklists(all: List<ChecklistModel>): List<ChecklistModel> {
        _statsFilter.value?.let { f -> return all.filter { it.id in f.checklistIds } }
        val date = _filterDate.value
        var list = if (date != null && !_isTodayMenu.value) all
                   else all.filter { inViewRange(it.dueDate) }
        if (date != null && !_isTodayMenu.value) list = list.filter {
            it.dueDate == date || it.startDate == date
        }
        val cat = _category.value ?: return list
        return list.filter { it.category == cat }
    }

    // ── 오늘 섹션: startDate~dueDate 범위에 오늘 포함, 또는 dueDate == 오늘
    fun todayTasks(all: List<TaskModel>): List<TaskModel> {
        val today = DateUtil.today(); val cat = _category.value
        return all.filter { t ->
            val inRange = if (!t.startDate.isNullOrBlank() && !t.dueDate.isNullOrBlank())
                today >= t.startDate!! && today <= t.dueDate!!
            else t.dueDate == today
            inRange && (cat == null || t.category == cat) &&
                !isEarlyCompletedHidden(t.isDone, t.startDate, t.completedAt)
        }
    }
    fun todayChecklists(all: List<ChecklistModel>): List<ChecklistModel> {
        val today = DateUtil.today(); val cat = _category.value
        return all.filter { cl ->
            val inRange = if (!cl.startDate.isNullOrBlank() && !cl.dueDate.isNullOrBlank())
                today >= cl.startDate!! && today <= cl.dueDate!!
            else cl.dueDate == today
            inRange && (cat == null || cl.category == cat) &&
                !isEarlyCompletedHidden(cl.isDone, cl.startDate, cl.completedAt)
        }
    }

    // ── 금주 섹션: startDate 있으면 startDate 기준, 없으면 dueDate 기준
    // 조기완료 숨김: 시작일 없고 마감일만 있는 항목 중 완료됐고 완료일이 오늘이 아닌 것 → 금주/차주/이후3주에서 제외
    private fun isEarlyCompletedHidden(isDone: Boolean, startDate: String?, completedAt: Long?): Boolean {
        if (!isDone || startDate != null) return false
        if (completedAt == null) return true
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val completedDay = java.time.Instant.ofEpochMilli(completedAt)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(fmt)
        return completedDay != LocalDate.now().format(fmt)
    }

    fun thisWeekTasks(all: List<TaskModel>): List<TaskModel> {
        val (start, end) = thisWeekRange(); val cat = _category.value
        return all.filter { t ->
            val inRange = if (!t.startDate.isNullOrBlank() && !t.dueDate.isNullOrBlank())
                t.startDate!! > start && t.startDate!! <= end
            else !t.dueDate.isNullOrBlank() && t.dueDate!! > start && t.dueDate!! <= end
            inRange && (cat == null || t.category == cat) && !isEarlyCompletedHidden(t.isDone, t.startDate, t.completedAt)
        }
    }
    fun thisWeekChecklists(all: List<ChecklistModel>): List<ChecklistModel> {
        val (start, end) = thisWeekRange(); val cat = _category.value
        return all.filter { cl ->
            val inRange = if (!cl.startDate.isNullOrBlank() && !cl.dueDate.isNullOrBlank())
                cl.startDate!! > start && cl.startDate!! <= end
            else !cl.dueDate.isNullOrBlank() && cl.dueDate!! > start && cl.dueDate!! <= end
            inRange && (cat == null || cl.category == cat) && !isEarlyCompletedHidden(cl.isDone, cl.startDate, cl.completedAt)
        }
    }

    private fun thisWeekRange(): Pair<String, String> {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val today = LocalDate.now()
        val sunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                     else today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
        return Pair(today.format(fmt), sunday.format(fmt))
    }

    // ── 차주 섹션
    fun nextWeekTasks(all: List<TaskModel>): List<TaskModel> {
        val (start, end) = nextWeekRange(); val cat = _category.value
        return all.filter { t ->
            val inRange = if (!t.startDate.isNullOrBlank() && !t.dueDate.isNullOrBlank())
                t.startDate!! > start && t.startDate!! <= end
            else !t.dueDate.isNullOrBlank() && t.dueDate!! > start && t.dueDate!! <= end
            inRange && (cat == null || t.category == cat) && !isEarlyCompletedHidden(t.isDone, t.startDate, t.completedAt)
        }
    }
    fun nextWeekChecklists(all: List<ChecklistModel>): List<ChecklistModel> {
        val (start, end) = nextWeekRange(); val cat = _category.value
        return all.filter { cl ->
            val inRange = if (!cl.startDate.isNullOrBlank() && !cl.dueDate.isNullOrBlank())
                cl.startDate!! > start && cl.startDate!! <= end
            else !cl.dueDate.isNullOrBlank() && cl.dueDate!! > start && cl.dueDate!! <= end
            inRange && (cat == null || cl.category == cat) && !isEarlyCompletedHidden(cl.isDone, cl.startDate, cl.completedAt)
        }
    }
    private fun nextWeekRange(): Pair<String, String> {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val today = LocalDate.now()
        val thisSunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                         else today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
        return Pair(thisSunday.format(fmt), thisSunday.plusWeeks(1).format(fmt))
    }

    // ── 이후 3주간 섹션
    fun next3WeeksTasks(all: List<TaskModel>): List<TaskModel> {
        val (start, end) = next3WeeksRange(); val cat = _category.value
        return all.filter { t ->
            val inRange = if (!t.startDate.isNullOrBlank() && !t.dueDate.isNullOrBlank())
                t.startDate!! > start && t.startDate!! <= end
            else !t.dueDate.isNullOrBlank() && t.dueDate!! > start && t.dueDate!! <= end
            inRange && (cat == null || t.category == cat) && !isEarlyCompletedHidden(t.isDone, t.startDate, t.completedAt)
        }
    }
    fun next3WeeksChecklists(all: List<ChecklistModel>): List<ChecklistModel> {
        val (start, end) = next3WeeksRange(); val cat = _category.value
        return all.filter { cl ->
            val inRange = if (!cl.startDate.isNullOrBlank() && !cl.dueDate.isNullOrBlank())
                cl.startDate!! > start && cl.startDate!! <= end
            else !cl.dueDate.isNullOrBlank() && cl.dueDate!! > start && cl.dueDate!! <= end
            inRange && (cat == null || cl.category == cat) && !isEarlyCompletedHidden(cl.isDone, cl.startDate, cl.completedAt)
        }
    }
    private fun next3WeeksRange(): Pair<String, String> {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val today = LocalDate.now()
        val thisSunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                         else today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
        return Pair(thisSunday.plusWeeks(1).format(fmt), thisSunday.plusWeeks(4).format(fmt))
    }

    // ── 최근 1주간 지연: 마감일이 (오늘-7일) ~ (오늘-1일) 사이이고 미완료
    fun overdueTasks(all: List<TaskModel>): List<TaskModel> {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val today = LocalDate.now()
        val from = today.minusDays(7).format(fmt)
        val yesterday = today.minusDays(1).format(fmt)
        val cat = _category.value
        return all.filter { t ->
            !t.isDone && !t.dueDate.isNullOrBlank() &&
                t.dueDate!! >= from && t.dueDate!! <= yesterday &&
                (cat == null || t.category == cat)
        }
    }
    fun overdueChecklists(all: List<ChecklistModel>): List<ChecklistModel> {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val today = LocalDate.now()
        val from = today.minusDays(7).format(fmt)
        val yesterday = today.minusDays(1).format(fmt)
        val cat = _category.value
        return all.filter { cl ->
            !cl.isDone && !cl.dueDate.isNullOrBlank() &&
                cl.dueDate!! >= from && cl.dueDate!! <= yesterday &&
                (cat == null || cl.category == cat)
        }
    }
    fun overdueSectionTitle(): String = "최근 1주간 지연"

    // ── 완료숨김 (오늘/전체/카테고리 공통, 로컬 저장)
    private val _hideCompleted = MutableStateFlow(
        repeatSettings?.getHideCompleted() ?: false
    )
    val hideCompleted: StateFlow<Boolean> = _hideCompleted
    val hideCompletedToday: StateFlow<Boolean> = _hideCompleted
    val hideCompletedGlobal: StateFlow<Boolean> = _hideCompleted
    fun toggleHideCompleted() {
        _hideCompleted.value = !_hideCompleted.value
        repeatSettings?.setHideCompleted(_hideCompleted.value)
    }
    fun toggleHideCompletedToday() = toggleHideCompleted()
    fun toggleHideCompletedGlobal() = toggleHideCompleted()
    private fun resetHideCompleted() { /* 메뉴 전환 시 리셋 안 함 */ }

    // 섹션 헤더 제목
    fun todaySectionTitle(): String {
        val d = LocalDate.now()
        val dow = DateUtil.koDow(d)
        return "오늘  ${d.format(DateTimeFormatter.ofPattern("yy.MM.dd"))}($dow)"
    }
    fun thisWeekSectionTitle(): String {
        val today = LocalDate.now()
        val sunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                     else today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
        val dow = DateUtil.koDow(sunday)
        return "금주  ~${sunday.format(DateTimeFormatter.ofPattern("yy.MM.dd"))}($dow)"
    }

    fun nextWeekSectionTitle(): String {
        val today = LocalDate.now()
        val thisSunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                         else today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
        val nextSunday = thisSunday.plusWeeks(1)
        val dow = DateUtil.koDow(nextSunday)
        return "차주  ~${nextSunday.format(DateTimeFormatter.ofPattern("yy.MM.dd"))}($dow)"
    }
    fun next3WeeksSectionTitle(): String {
        val today = LocalDate.now()
        val thisSunday = if (today.dayOfWeek == DayOfWeek.SUNDAY) today
                         else today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
        val endSunday = thisSunday.plusWeeks(4)
        val dow = DateUtil.koDow(endSunday)
        return "이후 3주간  ~${endSunday.format(DateTimeFormatter.ofPattern("yy.MM.dd"))}($dow)"
    }

    // 오늘 메뉴 카운트 (금주 마감 전체)
    fun todayMenuCount(allTasks: List<TaskModel>, allCls: List<ChecklistModel>, allDDays: List<com.done.app.model.DDayModel> = emptyList()): Pair<Int,Int> {
        val t  = todayTasks(allTasks) + thisWeekTasks(allTasks) + nextWeekTasks(allTasks) + next3WeeksTasks(allTasks)
        val c  = todayChecklists(allCls) + thisWeekChecklists(allCls) + nextWeekChecklists(allCls) + next3WeeksChecklists(allCls)
        val dd = todayDDays(allDDays) + todayEvents(allDDays) + thisWeekEvents(allDDays) + nextWeekEvents(allDDays) + next3WeeksEvents(allDDays)
        val total = t.size + c.size + dd.size
        val done  = t.count { it.isDone } + c.count { it.isDone } + dd.count { it.isDone }
        return Pair(done, total)
    }

    fun toggleTask(task: TaskModel)         = scope.launch { taskRepo.toggleDone(task) }
    fun toggleLockTask(task: TaskModel)     = scope.launch { taskRepo.update(task.copy(isLocked = !task.isLocked)) }
    fun toggleLockChecklist(cl: ChecklistModel) = scope.launch { checklistRepo.update(cl.copy(isLocked = !cl.isLocked)) }
    fun toggleLockDDay(d: DDayModel)        = scope.launch { ddayRepo.update(d.copy(isLocked = !d.isLocked)) }
    fun toggleLockMemo(memo: MemoModel) = scope.launch { memoRepo?.update(memo.copy(isLocked = !memo.isLocked)) }

    // wholeGroup = true: 반복 그룹 전체 삭제, false: 이 회차만 삭제
    /** 삭제 직전에 휴지통에 기록하는 곳 (데스크탑 TrashStore) */
    var trashSink: com.done.app.trash.TrashSink? = null

    fun deleteTask(task: TaskModel, wholeGroup: Boolean = false) = scope.launch {
        trashSink?.tasks(if (wholeGroup) taskGroupMembers(task) else listOf(task))
        if (wholeGroup) taskRepo.deleteGroup(task) else taskRepo.delete(task)
    }
    private suspend fun withItems(c: ChecklistModel) = c to checklistRepo.getItems(c.id)
    fun deleteChecklist(cl: ChecklistModel, wholeGroup: Boolean = false) = scope.launch {
        trashSink?.checklists((if (wholeGroup) clGroupMembers(cl) else listOf(cl)).map { withItems(it) })
        if (wholeGroup) checklistRepo.deleteGroup(cl) else checklistRepo.delete(cl)
    }
    // 첨부 정리용: 그룹 전체 회차 조회 (자기 자신 포함)
    suspend fun taskGroupMembers(t: TaskModel): List<TaskModel> =
        t.repeatGroupId?.let { taskRepo.getByRepeatGroupId(it, -1L) } ?: listOf(t)
    suspend fun clGroupMembers(c: ChecklistModel): List<ChecklistModel> =
        c.repeatGroupId?.let { checklistRepo.getByGroupId(it, -1L) } ?: listOf(c)
    fun toggleChecklist(cl: ChecklistModel) = scope.launch { checklistRepo.toggleDone(cl) }
    fun toggleChecklistItem(item: ChecklistItemModel) =
        scope.launch { checklistRepo.updateItem(item.copy(isDone = !item.isDone)) }
    fun renameChecklistItems(items: List<ChecklistItemModel>) = scope.launch {
        items.forEach { checklistRepo.updateItem(it) }
    }
    fun updateItemMemo(item: ChecklistItemModel, memo: String?) = scope.launch {
        checklistRepo.updateItem(item.copy(memo = memo?.take(27)?.ifBlank { null }))
    }
    /** 주간운동 운동 기록 저장 + 완료 체크를 한 번에 */
    fun saveExerciseMemo(item: ChecklistItemModel, memo: String) = scope.launch {
        // 빈 메모(초기화)면 메모를 지우고 체크도 해제
        checklistRepo.updateItem(item.copy(memo = memo.take(27).ifBlank { null }, isDone = memo.isNotBlank()))
    }
    fun deleteChecklistItem(item: ChecklistItemModel) =
        scope.launch { checklistRepo.deleteItem(item.id) }

    fun deleteSelected() = scope.launch {
        _selected.value.forEach { key ->
            when {
                key.startsWith("T:") -> key.removePrefix("T:").toLongOrNull()
                    ?.let { taskRepo.getById(it)?.let { t -> if (!t.isLocked) { trashSink?.tasks(listOf(t)); taskRepo.delete(t) } } }
                key.startsWith("C:") -> key.removePrefix("C:").toLongOrNull()
                    ?.let { checklistRepo.getById(it)?.let { c -> if (!c.isLocked) { trashSink?.checklists(listOf(withItems(c))); checklistRepo.delete(c) } } }
                key.startsWith("dday:") -> key.removePrefix("dday:").toLongOrNull()
                    ?.let { ddayRepo.getById(it)?.let { d -> if (!d.isLocked) { trashSink?.ddays(listOf(d)); ddayRepo.delete(d) } } }
                key.startsWith("M:") -> key.removePrefix("M:").toLongOrNull()
                    ?.let { id -> memoRepo?.getById(id)?.let { m -> if (!m.isLocked) { trashSink?.memos(listOf(m)); memoRepo.deleteById(id) } } }
            }
        }
        _selected.value = emptySet()
    }

    fun copySelected() = scope.launch {
        _selected.value.toList().forEach { key ->
            when {
                key.startsWith("T:") -> {
                    val id = key.removePrefix("T:").toLongOrNull() ?: return@forEach
                    taskRepo.getById(id)?.let { task ->
                        val newId = System.currentTimeMillis()
                        taskRepo.insert(task.copy(id = newId, title = "${task.title} (복사)",
                            isDone = false, repeat = RepeatType.NONE,
                            repeatEndDate = null, createdAt = newId))
                    }
                }
                key.startsWith("C:") -> {
                    val id = key.removePrefix("C:").toLongOrNull() ?: return@forEach
                    val cl = checklistRepo.getById(id) ?: return@forEach
                    val items = checklistRepo.getItems(id).map { it.title }
                    val newId = System.currentTimeMillis()
                    checklistRepo.insert(cl.copy(id = newId, title = "${cl.title} (복사)",
                        isDone = false, repeat = RepeatType.NONE,
                        repeatGroupId = null, createdAt = newId))
                    items.forEachIndexed { idx, title ->
                        checklistRepo.insertItem(ChecklistItemModel(checklistId = newId, title = title, order = idx))
                    }
                }
                key.startsWith("dday:") -> {
                    val id = key.removePrefix("dday:").toLongOrNull() ?: return@forEach
                    ddayRepo.getById(id)?.let { d ->
                        val newId = System.currentTimeMillis()
                        ddayRepo.insert(d.copy(id = newId, title = "${d.title} (복사)",
                            createdAt = newId, updatedAt = newId))
                    }
                }
                key.startsWith("M:") -> {
                    val id = key.removePrefix("M:").toLongOrNull() ?: return@forEach
                    memoRepo?.getById(id)?.let { m ->
                        val now = System.currentTimeMillis()
                        memoRepo.insert(m.copy(id = now, createdAt = now, updatedAt = now))
                    }
                }
            }
        }
        _selected.value = emptySet()
    }

    /** 구글 캘린더 일정 ID 를 할일에 기록 (updatedAt 갱신 → 동기화) */
    fun linkGoogleEvent(taskId: Long, eventId: String?) = scope.launch {
        taskRepo.getById(taskId)?.let { taskRepo.update(it.copy(googleEventId = eventId)) }
    }

    fun saveTask(task: TaskModel, detachOnly: Boolean = false) = scope.launch {
        val existing = taskRepo.getById(task.id)
        if (existing != null) {
            // 반복 해제 + 그룹 정리: 함께 삭제되는 나머지 회차를 휴지통에 보관
            if (existing.repeat != RepeatType.NONE && task.repeat == RepeatType.NONE && !detachOnly) {
                existing.repeatGroupId?.let { gid -> trashSink?.tasks(taskRepo.getByRepeatGroupId(gid, existing.id)) }
            }
            taskRepo.saveEdit(existing, task, detachOnly)
        } else {
            val rs = repeatSettings
            if (rs != null && task.repeat != RepeatType.NONE) {
                val weeklyDay  = rs.getWeeklyDay(); val monthlyDay = rs.getMonthlyDay()
                val firstDate  = DateUtil.firstRepeatDate(task.repeat, weeklyDay, monthlyDay)
                val first      = task.copy(dueDate = firstDate, repeatGroupId = task.id, repeatEndDate = null)
                taskRepo.insert(first)
                val count = when (task.repeat) {
                    RepeatType.DAILY   -> rs.getDailyCount()
                    RepeatType.WEEKLY  -> rs.getWeeklyCount()
                    RepeatType.MONTHLY -> rs.getMonthlyCount()
                    else -> 1
                }
                var prevDate = firstDate
                repeat(count - 1) { i ->
                    val next = DateUtil.nextRepeatDate(prevDate, task.repeat, weeklyDay = weeklyDay, monthlyDay = monthlyDay)
                    val newId = System.currentTimeMillis() + i + 1
                    taskRepo.insert(first.copy(id = newId, dueDate = next, isDone = false, createdAt = newId))
                    prevDate = next
                }
            } else taskRepo.insert(task)
        }
    }

    fun saveNewChecklist(cl: ChecklistModel, items: List<String>) = scope.launch {
        val rs = repeatSettings
        if (rs != null && cl.repeat != RepeatType.NONE) {
            val weeklyDay  = rs.getWeeklyDay(); val monthlyDay = rs.getMonthlyDay()
            val groupId    = cl.id
            val firstDate  = DateUtil.firstRepeatDate(cl.repeat, weeklyDay, monthlyDay)
            val first      = cl.copy(dueDate = firstDate, repeatGroupId = groupId)
            checklistRepo.insert(first)
            items.forEachIndexed { idx, title ->
                checklistRepo.insertItem(ChecklistItemModel(checklistId = first.id, title = title, order = idx))
            }
            val count = when (cl.repeat) {
                RepeatType.DAILY   -> rs.getDailyCount()
                RepeatType.WEEKLY  -> rs.getWeeklyCount()
                RepeatType.MONTHLY -> rs.getMonthlyCount()
                else -> 1
            }
            var prevDate = firstDate
            repeat(count - 1) { i ->
                val next = DateUtil.nextRepeatDate(prevDate, cl.repeat, weeklyDay = weeklyDay, monthlyDay = monthlyDay)
                val newId = System.currentTimeMillis() + i + 1
                checklistRepo.insert(first.copy(id = newId, dueDate = next, isDone = false, createdAt = newId))
                items.forEachIndexed { idx, title ->
                    checklistRepo.insertItem(ChecklistItemModel(checklistId = newId, title = title, order = idx))
                }
                prevDate = next
            }
        } else {
            checklistRepo.insert(cl)
            items.forEachIndexed { idx, title ->
                checklistRepo.insertItem(ChecklistItemModel(checklistId = cl.id, title = title, order = idx))
            }
        }
    }

    // CSV import 전용: 완료여부 포함 하위항목 저장
    fun saveNewChecklistWithItems(cl: ChecklistModel, items: List<Pair<String, Boolean>>) = scope.launch {
        val rs = repeatSettings
        val firstDate = if (rs != null && cl.repeat != RepeatType.NONE)
            DateUtil.firstRepeatDate(cl.repeat, rs.getWeeklyDay(), rs.getMonthlyDay()) else cl.dueDate
        val clToSave = cl.copy(dueDate = firstDate, repeatGroupId = if (cl.repeat != RepeatType.NONE) cl.id else null)
        checklistRepo.insert(clToSave)
        items.forEachIndexed { idx, (title, isDone) ->
            checklistRepo.insertItem(ChecklistItemModel(
                checklistId = clToSave.id, title = title, isDone = isDone, order = idx))
        }
    }

    fun saveEditChecklist(orig: ChecklistModel, updated: ChecklistModel,
                           addedItems: List<String>, deletedItemIds: List<Long>,
                           detachOnly: Boolean = false) = scope.launch {
        if (orig.repeat != RepeatType.NONE && updated.repeat == RepeatType.NONE && !detachOnly) {
            orig.repeatGroupId?.let { gid ->
                trashSink?.checklists(checklistRepo.getByGroupId(gid, orig.id).map { withItems(it) })
            }
        }
        checklistRepo.saveEdit(orig, updated, addedItems, deletedItemIds, detachOnly)
    }

    suspend fun getChecklistItems(checklistId: Long): List<ChecklistItemModel> =
        checklistRepo.getItems(checklistId)

    /** 검색어를 포함하는 체크리스트 ID 집합 (하위항목 포함) */
    suspend fun searchChecklistIds(query: String): Set<Long> {
        val q = checklists.value
        val matchIds = mutableSetOf<Long>()
        val ql = query.lowercase()
        q.forEach { cl ->
            if (cl.title.lowercase().contains(ql) || cl.note?.lowercase()?.contains(ql) == true) {
                matchIds.add(cl.id)
            } else {
                val items = checklistRepo.getItems(cl.id)
                if (items.any { it.title.lowercase().contains(ql) || it.memo?.lowercase()?.contains(ql) == true }) matchIds.add(cl.id)
            }
        }
        return matchIds
    }

    fun addChecklistItem(checklistId: Long, title: String) = scope.launch {
        val items = checklistRepo.getItems(checklistId)
        checklistRepo.addItemToGroup(ChecklistItemModel(checklistId = checklistId, title = title, order = items.size))
    }

    fun addCategory(name: String)    = scope.launch { categoryRepo.insert(name.take(6)) }
    fun deleteCategory(name: String) = scope.launch { categoryRepo.delete(name) }

    // ── 카테고리 일괄 작업 ─────────────────────────────────
    /** 되돌리기 한 건: 항목 키(T:id, C:id, dday:id, M:id) + 바꾸기 전 카테고리 */
    data class CatChange(val key: String, val old: String?)
    data class CatResult(val changes: List<CatChange>, val locked: Int)

    /**
     * 선택한 항목들의 카테고리를 한 번에 바꿈 (category = null 이면 해제)
     *  - 반복 할일·체크리스트는 같은 반복 묶음 전체를 바꿈
     *  - 잠긴 항목은 건너뜀 (개수 반환)
     *  - 되돌리기용 이전 값 반환
     */
    suspend fun setCategoryFor(keys: Collection<String>, category: String?): CatResult {
        val cat = category?.trim()?.takeIf { it.isNotEmpty() }?.take(6)
        if (cat != null) categoryRepo.insert(cat)
        val done = linkedMapOf<String, CatChange>()
        var locked = 0
        keys.forEach { key ->
            val id = key.substringAfter(":").toLongOrNull() ?: return@forEach
            when {
                key.startsWith("T:") -> {
                    val t = taskRepo.getById(id) ?: return@forEach
                    val group = t.repeatGroupId?.let { g -> taskRepo.getByRepeatGroupId(g, -1L) }?.takeIf { it.isNotEmpty() } ?: listOf(t)
                    group.forEach { x ->
                        val k = "T:${x.id}"
                        when {
                            k in done -> {}
                            x.isLocked -> locked++
                            x.category != cat -> { done[k] = CatChange(k, x.category); taskRepo.update(x.copy(category = cat)) }
                        }
                    }
                }
                key.startsWith("C:") -> {
                    val c = checklistRepo.getById(id) ?: return@forEach
                    val group = c.repeatGroupId?.let { g -> checklistRepo.getByGroupId(g, -1L) }?.takeIf { it.isNotEmpty() } ?: listOf(c)
                    group.forEach { x ->
                        val k = "C:${x.id}"
                        when {
                            k in done -> {}
                            x.isLocked -> locked++
                            x.category != cat -> { done[k] = CatChange(k, x.category); checklistRepo.update(x.copy(category = cat)) }
                        }
                    }
                }
                key.startsWith("dday:") -> {
                    val d = ddayRepo.getById(id) ?: return@forEach
                    when {
                        d.isLocked -> locked++
                        d.category != cat -> { done[key] = CatChange(key, d.category); ddayRepo.update(d.copy(category = cat)) }
                    }
                }
                key.startsWith("M:") -> {
                    val m = memoRepo?.getById(id) ?: return@forEach
                    when {
                        m.isLocked -> locked++
                        m.category != cat -> { done[key] = CatChange(key, m.category); memoRepo.update(m.copy(category = cat)) }
                    }
                }
            }
        }
        _selected.value = emptySet()
        return CatResult(done.values.toList(), locked)
    }

    /** setCategoryFor 되돌리기 */
    suspend fun undoCategory(changes: List<CatChange>) {
        changes.forEach { ch ->
            val id = ch.key.substringAfter(":").toLongOrNull() ?: return@forEach
            when {
                ch.key.startsWith("T:") -> taskRepo.getById(id)?.let { taskRepo.update(it.copy(category = ch.old)) }
                ch.key.startsWith("C:") -> checklistRepo.getById(id)?.let { checklistRepo.update(it.copy(category = ch.old)) }
                ch.key.startsWith("dday:") -> ddayRepo.getById(id)?.let { ddayRepo.update(it.copy(category = ch.old)) }
                ch.key.startsWith("M:") -> memoRepo?.getById(id)?.let { memoRepo.update(it.copy(category = ch.old)) }
            }
        }
    }

    // ── 일괄 변경 (BulkEdit) ─────────────────────────────────
    private val _lastBulk = MutableStateFlow<BulkEdit.Undo?>(null)
    /** 마지막 일괄 변경 (되돌리기용, 앱을 끄면 사라짐) */
    val lastBulk: StateFlow<BulkEdit.Undo?> = _lastBulk

    /** 일괄 변경 대상 전체 (메모 제외) */
    suspend fun bulkTargets(): List<BulkEdit.Target> =
        taskRepo.getAllFlow().first().map { BulkEdit.targetOf(it) } +
        checklistRepo.getAllFlow().first().map { BulkEdit.targetOf(it) } +
        ddayRepo.getAllFlow().first().map { BulkEdit.targetOf(it) }

    private suspend fun bulkSave(o: Any) {
        when (o) {
            is TaskModel -> taskRepo.update(o.copy(updatedAt = System.currentTimeMillis()))
            is ChecklistModel -> checklistRepo.update(o.copy(updatedAt = System.currentTimeMillis()))
            is DDayModel -> {
                ddayRepo.update(o)
                if (o.isEvent) ddayRepo.getById(o.id)?.let { pushEventToCalendar(it) }   // 구글 캘린더도 옮김
            }
        }
    }

    /** 일괄 삭제 되돌리기: (휴지통 종류 "task"/"checklist"/"dday", 원래 ID) → 복구 개수 (데스크탑에서 주입) */
    var bulkRestore: (suspend (List<Pair<String, Long>>) -> Int)? = null
    private val _bulkNotice = MutableStateFlow<String?>(null)
    /** 일괄 변경 결과 안내 (실행 취소 1회 가능). 다른 화면에 다녀와도 유지, 닫거나 되돌리면 사라짐 */
    val bulkNotice: StateFlow<String?> = _bulkNotice
    fun dismissBulkNotice() { _bulkNotice.value = null }

    /** 미리보기에서 고른 계획을 적용. 반환: 되돌리기 묶음 */
    suspend fun bulkApply(plans: List<BulkEdit.Plan>, label: String, notice: String = label): BulkEdit.Undo {
        val before = mutableListOf<Any>()
        val deleted = mutableListOf<Pair<String, Long>>()
        plans.forEach { p ->
            val after = p.after ?: return@forEach
            if (after is BulkEdit.Del) {
                when (val o = after.orig) {
                    is TaskModel -> taskRepo.getById(o.id)?.let { t -> trashSink?.tasks(listOf(t)); taskRepo.delete(t); deleted += "task" to t.id }
                    is ChecklistModel -> checklistRepo.getById(o.id)?.let { c -> trashSink?.checklists(listOf(withItems(c))); checklistRepo.delete(c); deleted += "checklist" to c.id }
                    is DDayModel -> ddayRepo.getById(o.id)?.let { d -> trashSink?.ddays(listOf(d)); ddayRepo.delete(d); deleted += "dday" to d.id }
                }
                return@forEach
            }
            if (after is ChecklistModel || after is TaskModel || after is DDayModel) {
                // 저장 직전 최신 값을 되돌리기용으로 보관
                val cur: Any? = when (after) {
                    is TaskModel -> taskRepo.getById(after.id)
                    is ChecklistModel -> checklistRepo.getById(after.id)
                    is DDayModel -> ddayRepo.getById(after.id)
                    else -> null
                }
                if (cur != null) { before += cur; bulkSave(after) }
            }
        }
        (plans.mapNotNull { (it.after as? TaskModel)?.category } + plans.mapNotNull { (it.after as? ChecklistModel)?.category } +
            plans.mapNotNull { (it.after as? DDayModel)?.category }).distinct().forEach { categoryRepo.insert(it) }
        _selected.value = emptySet()
        _bulkNotice.value = notice
        return BulkEdit.Undo(label, before, deleted).also { _lastBulk.value = it }
    }

    /** 마지막 일괄 변경을 바꾸기 전 상태로 되돌림 */
    suspend fun bulkUndo(u: BulkEdit.Undo) {
        u.before.forEach { bulkSave(it) }
        if (u.deleted.isNotEmpty()) bulkRestore?.invoke(u.deleted)   // 휴지통에서 복구 (새 ID)
        if (_lastBulk.value === u) { _lastBulk.value = null; _bulkNotice.value = null }
    }

    /** 설정의 "이름 바꾸기 / 다른 카테고리로 합치기": from 의 모든 항목(반복·잠긴 항목 포함)을 to 로 옮기고 from 삭제 */
    suspend fun moveCategory(from: String, to: String): Int {
        val target = to.trim().take(6)
        if (target.isEmpty() || target == from) return 0
        categoryRepo.insert(target)
        var n = 0
        taskRepo.getAllFlow().first().filter { it.category == from }.forEach { taskRepo.update(it.copy(category = target)); n++ }
        checklistRepo.getAllFlow().first().filter { it.category == from }.forEach { checklistRepo.update(it.copy(category = target)); n++ }
        ddayRepo.getAllFlow().first().filter { it.category == from }.forEach { ddayRepo.update(it.copy(category = target)); n++ }
        memoRepo?.getAll()?.filter { it.category == from }?.forEach { memoRepo.update(it.copy(category = target)); n++ }
        categoryRepo.delete(from)
        return n
    }

    /** 해당 카테고리가 지정된 할일/체크리스트/D-Day/메모 개수 (삭제 가능 여부 판단용) */
    suspend fun categoryUsageCount(name: String): Int =
        taskRepo.getAllFlow().first().count { it.category == name } +
        checklistRepo.getAllFlow().first().count { it.category == name } +
        ddayRepo.getAllFlow().first().count { it.category == name } +
        (memoRepo?.getAll()?.count { it.category == name } ?: 0)

    fun saveDDay(d: DDayModel) = scope.launch {
        if (ddayRepo.getById(d.id) != null) ddayRepo.update(d)
        else ddayRepo.insert(d)
    }
    /** 일정을 구글 캘린더에 반영하는 훅 (데스크탑에서 주입). 반영 후 호출할 콜백을 받는다. */
    var eventCalendarPush: ((DDayModel, () -> Unit, (String) -> Unit) -> Unit)? = null
    /** onFail: 캘린더 반영 실패 시 오류 메시지 (연결 안 됨이면 호출 안 함) */
    fun pushEventToCalendar(d: DDayModel, onFail: (String) -> Unit = {}, onDone: () -> Unit = {}) {
        eventCalendarPush?.invoke(d, onDone, onFail)
    }
    fun linkDDayGoogleEvent(id: Long, gid: String?) = scope.launch {
        ddayRepo.getById(id)?.let { ddayRepo.updateRaw(it.copy(googleEventId = gid)) }
    }

    fun deleteDDay(d: DDayModel) = scope.launch { trashSink?.ddays(listOf(d)); ddayRepo.delete(d) }
}
