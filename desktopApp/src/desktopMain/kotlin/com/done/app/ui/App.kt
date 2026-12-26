package com.done.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.done.app.data.DesktopSyncManager
import com.done.app.repository.CategoryRepository
import com.done.app.util.RepeatSettingsStore
import com.done.app.util.DateUtil
import com.done.app.viewmodel.HomeTab
import com.done.app.viewmodel.HomeViewModel
import com.done.app.viewmodel.SortOrder
import kotlinx.coroutines.launch

enum class NavScreen { HOME, CALENDAR, STATS, TRASH, SETTINGS }

@Composable
fun App(vm: HomeViewModel, categoryRepo: CategoryRepository,
        syncManager: DesktopSyncManager,
        repeatSettings: RepeatSettingsStore? = null,
        attachmentRepo: com.done.app.data.DesktopAttachmentRepository? = null,
        taskRepo: com.done.app.data.DesktopTaskRepository? = null,
        checklistRepo: com.done.app.data.DesktopChecklistRepository? = null,
        ddayRepo: com.done.app.data.DesktopDDayRepository? = null,
        memoRepo: com.done.app.data.DesktopMemoRepository? = null,
        trashStore: com.done.app.data.TrashStore? = null) {
    val categories by vm.categories.collectAsState()
    var navScreen  by remember { mutableStateOf(NavScreen.HOME) }
    val appScope   = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val range = repeatSettings?.getViewRange() ?: "month"
        vm.setViewRange(range)
        vm.activateTodayMenu()
        vm.setSortOrder(SortOrder.BY_TYPE_ASC)
    }

    MaterialTheme(colorScheme = AppColorScheme) {
        GoogleReconnectPrompt()   // 구글 캘린더 연결이 만료됐으면 다시 연결 창 표시
        val density = androidx.compose.ui.platform.LocalDensity.current
        var navWidth by remember { mutableStateOf(200.dp) }
        val minNavWidth = 160.dp
        val maxNavWidth = 320.dp

        Row(Modifier.fillMaxSize().background(AppColors.bg)) {
            SideNav(vm = vm, categories = categories,
                currentScreen = navScreen, onNavigate = { navScreen = it },
                syncManager = syncManager, navWidth = navWidth)
            // 드래그 가능한 구분선
            Box(modifier = Modifier
                .fillMaxHeight().width(4.dp)
                .background(AppColors.border)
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
                                    navWidth = (navWidth + deltaDp).coerceIn(minNavWidth, maxNavWidth)
                                    drag.consume()
                                }
                            } while (drag.pressed)
                        }
                    }
                }
                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon(
                    java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)))
            )
            Column(Modifier.weight(1f).fillMaxHeight()) {
                when (navScreen) {
                    NavScreen.HOME     -> HomeScreen(vm = vm, categoryRepo = categoryRepo,
                        onNavigate = { navScreen = it },
                        syncManager = syncManager, attachmentRepo = attachmentRepo,
                        desktopRepeatSettings = repeatSettings as? com.done.app.data.DesktopRepeatSettings,
                        ddayRepo = ddayRepo)
                    NavScreen.CALENDAR -> CalendarScreen(vm = vm, onDateSelected = { navScreen = NavScreen.HOME })
                    NavScreen.STATS    -> StatsScreen(taskRepo = taskRepo, checklistRepo = checklistRepo,
                        ddayRepo = ddayRepo, repeatSettings = repeatSettings,
                        categoryOrder = categories,
                        onOpenList = { f ->
                            // 통계 목록의 항목들만 홈 화면에 표시 (해제하면 통계로 복귀)
                            vm.setStatsFilter(f)
                            navScreen = NavScreen.HOME
                        })
                    NavScreen.TRASH    -> TrashScreen(store = trashStore,
                        onChanged = { report ->
                            appScope.launch {
                                syncManager.notifyChanged()
                                // 복구한 일정은 캘린더에 즉시 반영 (실패하면 메시지 표시, 5분 주기 재시도가 이어받음)
                                ddayRepo?.getAll()?.filter { it.isEvent && it.googleEventId == null }
                                    ?.forEach { d -> vm.pushEventToCalendar(d, onFail = report) }
                            }
                        })
                    NavScreen.SETTINGS -> SettingsScreen(vm = vm, categoryRepo = categoryRepo,
                        syncManager = syncManager, repeatSettings = repeatSettings,
                        taskRepo = taskRepo, checklistRepo = checklistRepo, ddayRepo = ddayRepo,
                        memoRepo = memoRepo)
                }
            }
        }
    }
}

// ── 카테고리 인덱스로 색상 반환
fun catColor(categories: List<String>, name: String): Color {
    val idx = categories.indexOf(name).takeIf { it >= 0 } ?: 0
    return AppColors.catColors[idx % AppColors.catColors.size]
}

@Composable
fun SideNav(vm: HomeViewModel, categories: List<String>,
            currentScreen: NavScreen, onNavigate: (NavScreen) -> Unit,
            syncManager: DesktopSyncManager? = null,
            navWidth: androidx.compose.ui.unit.Dp = 200.dp) {
    val statsFilter  by vm.statsFilter.collectAsState()
    val currentTab   by vm.currentTab.collectAsState()
    val selectedCat  by vm.selectedCategory.collectAsState()
    val filterDate   by vm.filterDate.collectAsState()
    val isMemoMenu   by vm.isMemoMenu.collectAsState()
    val isUnassigned by vm.isCategoryUnassigned.collectAsState()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .width(navWidth).fillMaxHeight()
            .background(AppColors.sidebarBg)
            .padding(top = 16.dp, bottom = 12.dp, start = 8.dp, end = 8.dp)
    ) {
        val goToday = { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.activateTodayMenu(); vm.setSortOrder(SortOrder.BY_TYPE_ASC) }
        Text("To Do",
            style = AppType.title.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
            color = AppColors.textPrimary,
            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                .clickable { goToday() }
                .padding(horizontal = 10.dp, vertical = 2.dp))

        Spacer(Modifier.height(14.dp))

        NavItem("전체", Icons.Default.List, badge = null, vPad = 5.dp,
            selected = currentScreen == NavScreen.HOME && statsFilter == null && currentTab == HomeTab.ALL && selectedCat == null && filterDate == null && !isMemoMenu && !isUnassigned
        ) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.deactivateTodayMenu(); vm.setTab(HomeTab.ALL); vm.setCategory(null); vm.setSortOrder(if (vm.hideCompleted.value) SortOrder.BY_TYPE_ASC else SortOrder.BY_TYPE) }

        NavItem("오늘", Icons.Default.Today, badge = null, vPad = 5.dp,
            selected = currentScreen == NavScreen.HOME && filterDate == DateUtil.today() && !isMemoMenu
        ) { goToday() }

        NavItem("미완료", Icons.Default.RadioButtonUnchecked, badge = null, vPad = 5.dp,
            selected = currentScreen == NavScreen.HOME && currentTab == HomeTab.UNDONE && selectedCat == null && filterDate == null && !isMemoMenu && !isUnassigned
        ) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.deactivateTodayMenu(); vm.setTab(HomeTab.UNDONE); vm.setCategory(null); vm.setSortOrder(SortOrder.ASC) }

        NavItem("완료", Icons.Default.CheckCircleOutline, badge = null, vPad = 5.dp,
            selected = currentScreen == NavScreen.HOME && currentTab == HomeTab.DONE && selectedCat == null && filterDate == null && !isMemoMenu && !isUnassigned
        ) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.deactivateTodayMenu(); vm.setTab(HomeTab.DONE); vm.setCategory(null); vm.setSortOrder(SortOrder.BY_DONE_DATE) }

        NavItem("통계", Icons.Default.BarChart, badge = null, vPad = 5.dp,
            selected = currentScreen == NavScreen.STATS || (currentScreen == NavScreen.HOME && statsFilter != null)
        ) { onNavigate(NavScreen.STATS) }

        NavItem("메모", Icons.Default.Edit, badge = null, vPad = 5.dp,
            selected = currentScreen == NavScreen.HOME && isMemoMenu
        ) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.activateMemoMenu(); vm.setSortOrder(SortOrder.BY_DONE_DATE) }

        Spacer(Modifier.height(12.dp))
        Text("MY LISTS", style = AppType.label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        ) {
            NavItemCat(name = "미지정",
                color = AppColors.textHint,
                selected = currentScreen == NavScreen.HOME && isUnassigned
            ) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.activateCategoryUnassigned(); vm.setSortOrder(if (vm.hideCompleted.value) SortOrder.BY_TYPE_ASC else SortOrder.BY_TYPE) }

            categories.forEachIndexed { idx, cat ->
                val color = AppColors.catColors[idx % AppColors.catColors.size]
                NavItemCat(name = cat, color = color,
                    selected = currentScreen == NavScreen.HOME && selectedCat == cat && !isMemoMenu && !isUnassigned
                ) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.HOME); vm.deactivateTodayMenu(); vm.setTab(HomeTab.ALL); vm.setCategory(cat); vm.setSortOrder(if (vm.hideCompleted.value) SortOrder.BY_TYPE_ASC else SortOrder.BY_TYPE) }
            }
        }
        Spacer(Modifier.height(12.dp))   // 마지막 카테고리와 동기화 버튼 사이 간격

        // Dropbox 동기화
        if (syncManager?.dropbox?.isInitialized() == true) {
            val syncState by syncManager.syncState.collectAsState()
            val (iconTint, label, icon) = when (syncState) {
                com.done.app.data.SyncState.SYNCING -> Triple(AppColors.textHint,    "동기화 중…", Icons.Default.Sync)
                com.done.app.data.SyncState.PENDING -> Triple(AppColors.textHint,    "업로드 대기", Icons.Default.CloudUpload)
                com.done.app.data.SyncState.SUCCESS -> Triple(AppColors.accent,      "완료",       Icons.Default.CloudDone)
                com.done.app.data.SyncState.FAILED  -> Triple(AppColors.danger,      "실패",       Icons.Default.CloudOff)
                else                                -> Triple(AppColors.textSecondary,"동기화",     Icons.Default.Sync)
            }
            Row(modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = syncState != com.done.app.data.SyncState.SYNCING) {
                    scope.launch {
                        syncManager._syncState.value = com.done.app.data.SyncState.SYNCING
                        val ok = syncManager.syncFromDropbox() && syncManager.syncToDropbox()
                        syncManager._syncState.value = if (ok) com.done.app.data.SyncState.SUCCESS else com.done.app.data.SyncState.FAILED
                        // 구글 캘린더: 연결돼 있으면 못 올린 일정 바로 올리기, 아니면 연결 안내
                        if (com.done.app.data.GoogleCalendar.service.isConnected) com.done.app.data.GoogleCalendar.onConnected?.invoke()
                        else com.done.app.data.GoogleCalendar.requestConnect("Dropbox 동기화는 끝났지만 구글 캘린더는 연결되어 있지 않아요.")
                        kotlinx.coroutines.delay(2000)
                        if (syncManager._syncState.value != com.done.app.data.SyncState.PENDING)
                            syncManager._syncState.value = com.done.app.data.SyncState.IDLE
                    }
                }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, modifier = Modifier.size(14.dp), tint = iconTint)
                Spacer(Modifier.width(7.dp))
                Text(label, style = AppType.caption, color = iconTint)
            }
            Spacer(Modifier.height(4.dp))
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.border))
        Spacer(Modifier.height(8.dp))

        NavItem("캘린더", Icons.Default.CalendarMonth, badge = null,
            selected = currentScreen == NavScreen.CALENDAR) {
            // 캘린더 진입 시 기존 필터/메뉴 상태 전부 초기화
            vm.deactivateTodayMenu()
            vm.deactivateMemoMenu()
            vm.deactivateCategoryUnassigned()
            vm.setCategory(null)
            vm.clearFilterDate()
            vm.setTab(HomeTab.ALL)
            scope.launch { syncManager?.syncFromDropboxIfNeeded() }
            onNavigate(NavScreen.CALENDAR)
        }
        NavItem("휴지통", Icons.Default.Delete, badge = null,
            selected = currentScreen == NavScreen.TRASH) { scope.launch { syncManager?.syncFromDropboxIfNeeded() }; onNavigate(NavScreen.TRASH) }
        NavItem("설정", Icons.Default.Settings, badge = null,
            selected = currentScreen == NavScreen.SETTINGS) { onNavigate(NavScreen.SETTINGS) }
    }
}

@Composable
fun NavItem(label: String, icon: ImageVector, badge: String?,
            selected: Boolean, vPad: androidx.compose.ui.unit.Dp = 8.dp, onClick: () -> Unit) {
    val bg  = if (selected) AppColors.selectedBg else Color.Transparent
    val fg  = if (selected) AppColors.primary else AppColors.textSecondary
    val fw  = if (selected) FontWeight.SemiBold else FontWeight.Normal

    Row(modifier = Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(bg)
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = vPad),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, modifier = Modifier.size(16.dp), tint = fg)
        Spacer(Modifier.width(10.dp))
        Text(label, style = AppType.body, color = fg, fontWeight = fw,
            modifier = Modifier.weight(1f), maxLines = 1)
        if (badge != null) {
            Box(modifier = Modifier
                .background(AppColors.surfaceElevated, RoundedCornerShape(10.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp)) {
                Text(badge, style = AppType.badge, color = AppColors.textSecondary,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun NavItemCat(name: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    val bg  = if (selected) AppColors.selectedBg else Color.Transparent
    val fg  = if (selected) AppColors.textPrimary else AppColors.textSecondary
    val fw  = if (selected) FontWeight.SemiBold else FontWeight.Normal

    Row(modifier = Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(bg)
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 4.dp)) {
        Box(modifier = Modifier
            .width(4.dp).height(18.dp)
            .background(color, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(10.dp))
        Text(name, style = AppType.body, color = fg, fontWeight = fw,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            lineHeight = 16.sp)
    }
}
