package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.done.app.data.DesktopSyncManager
import com.done.app.repository.CategoryRepository
import com.done.app.util.RepeatSettingsStore
import com.done.app.viewmodel.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: HomeViewModel, categoryRepo: CategoryRepository,
                   syncManager: DesktopSyncManager,
                   repeatSettings: RepeatSettingsStore? = null,
                   taskRepo: com.done.app.data.DesktopTaskRepository? = null,
                   checklistRepo: com.done.app.data.DesktopChecklistRepository? = null,
                   ddayRepo: com.done.app.data.DesktopDDayRepository? = null,
                   memoRepo: com.done.app.data.DesktopMemoRepository? = null) {
    val categories by vm.categories.collectAsState()
    var showAddCategory by remember { mutableStateOf(false) }
    var newCatName  by remember { mutableStateOf("") }
    var catError    by remember { mutableStateOf("") }
    var showDropboxAuth by remember { mutableStateOf(false) }
    var dropboxEmail by remember { mutableStateOf<String?>(null) }
    var syncStatus  by remember { mutableStateOf("") }
    val desktopRepeat = repeatSettings as? com.done.app.data.DesktopRepeatSettings
    var wifiOnly    by remember { mutableStateOf(desktopRepeat?.getWifiOnlyUpload() ?: false) }

    // 첨부파일 최대 크기 스텝 목록
    val attachSizeSteps = listOf(
        30L  * 1024 * 1024  to "30 MB",
        100L * 1024 * 1024  to "100 MB",
        300L * 1024 * 1024  to "300 MB",
        500L * 1024 * 1024  to "500 MB",
        1024L * 1024 * 1024 to "1 GB"
    )
    var attachSizeIdx by remember {
        val cur = desktopRepeat?.getMaxAttachmentBytes() ?: (30L * 1024 * 1024)
        mutableStateOf(attachSizeSteps.indexOfFirst { it.first == cur }.takeIf { it >= 0 } ?: 0)
    }
    val scope = rememberCoroutineScope()
    var catBlockMsg by remember { mutableStateOf<String?>(null) }
    var catEdit by remember { mutableStateOf<String?>(null) }   // 이름 바꾸기·합치기 창
    var catInfo by remember { mutableStateOf<String?>(null) }   // 마지막 바꾸기 결과

    LaunchedEffect(syncManager.dropbox.isInitialized()) {
        if (syncManager.dropbox.isInitialized())
            dropboxEmail = syncManager.dropbox.getAccountEmail()
    }

    val scrollState = rememberScrollState()
    val showScrollbar = scrollState.canScrollForward || scrollState.canScrollBackward

    // 섹션 바로가기: 각 섹션의 세로 위치를 기록해 두고 칩을 누르면 그 위치로 스크롤
    val anchors = remember { mutableStateMapOf<String, Int>() }
    fun Modifier.anchor(key: String) = this.onGloballyPositioned { anchors[key] = it.positionInParent().y.toInt() }
    val jumpScope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(AppColors.bg)) {
    // ── 상단 고정: 제목 + 섹션 바로가기 칩
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp)) {
        Text("설정", style = AppType.title, fontWeight = FontWeight.Bold, color = AppColors.textPrimary)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("theme" to "테마", "sync" to "동기화", "cal" to "캘린더", "cat" to "카테고리", "repeat" to "반복",
                   "view" to "기본보기", "notify" to "알림", "io" to "Exp/Imp", "about" to "About").forEach { (k, lbl) ->
                Box(Modifier.clip(RoundedCornerShape(12.dp))
                    .background(AppColors.surface)
                    .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
                    .clickable { anchors[k]?.let { y -> jumpScope.launch { scrollState.animateScrollTo(y) } } }
                    .padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Text(lbl, style = AppType.caption, color = AppColors.textSecondary)
                }
            }
        }
    }
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
    Column(modifier = Modifier.fillMaxSize()
        .verticalScroll(scrollState).padding(start = 24.dp, end = 24.dp, bottom = 24.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {

        // ── 테마
        SettingsSection("테마", Modifier.anchor("theme")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeModeButton(
                    label = "다크 모드",
                    icon = Icons.Default.DarkMode,
                    selected = ThemeState.isDark,
                    onClick = { ThemeState.set(true) }
                )
                ThemeModeButton(
                    label = "라이트 모드",
                    icon = Icons.Default.LightMode,
                    selected = !ThemeState.isDark,
                    onClick = { ThemeState.set(false) }
                )
            }
        }

        // ── Dropbox 동기화
        SettingsSection("DROPBOX 동기화", Modifier.anchor("sync")) {
            if (syncManager.dropbox.isInitialized()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("연결됨", style = AppType.body, color = AppColors.accent, fontWeight = FontWeight.Medium)
                        if (dropboxEmail != null)
                            Text(dropboxEmail!!, style = AppType.caption, color = AppColors.textSecondary)
                    }
                    TextButton(onClick = { syncManager.dropbox.logout(); dropboxEmail = null; syncStatus = "" },
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("연결 해제", style = AppType.caption, color = AppColors.danger)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        syncStatus = "업로드 중..."
                        scope.launch {
                            val dataOk = syncManager.syncToDropbox()
                            syncStatus = if (dataOk) "업로드 완료" else "업로드 실패"
                        }
                    }, modifier = Modifier.weight(1f).height(32.dp),
                        shape = RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Default.Sync, null, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("업로드", style = AppType.caption)
                    }
                    OutlinedButton(onClick = {
                        syncStatus = "다운로드 중..."
                        scope.launch { syncStatus = if (syncManager.syncFromDropbox()) "다운로드 완료" else "다운로드 실패" }
                    }, modifier = Modifier.weight(1f).height(32.dp),
                        shape = RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Default.Sync, null, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("다운로드", style = AppType.caption)
                    }
                }
                // Wi-Fi 전용 파일 업로드 설정
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Wi-Fi 연결 시에만 파일 업로드", style = AppType.body)
                        Text("데이터 절약을 위해 Wi-Fi 연결 시에만 첨부파일을 업로드합니다",
                            style = AppType.caption, color = AppColors.textSecondary)
                    }
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = { v ->
                            wifiOnly = v
                            desktopRepeat?.setWifiOnlyUpload(v)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White,
                            checkedTrackColor = AppColors.primary)
                    )
                }
                // 첨부파일 최대 크기
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = AppColors.divider)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("첨부파일 최대 크기", style = AppType.body)
                        Text("이 크기를 초과하는 파일은 첨부할 수 없습니다",
                            style = AppType.caption, color = AppColors.textSecondary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (attachSizeIdx > 0) {
                                    attachSizeIdx--
                                    desktopRepeat?.setMaxAttachmentBytes(attachSizeSteps[attachSizeIdx].first)
                                }
                            },
                            modifier = Modifier.size(32.dp),
                            enabled = attachSizeIdx > 0
                        ) {
                            Icon(Icons.Default.Remove, null,
                                modifier = Modifier.size(16.dp),
                                tint = if (attachSizeIdx > 0) AppColors.textPrimary else AppColors.textHint)
                        }
                        Text(
                            attachSizeSteps[attachSizeIdx].second,
                            style = AppType.body,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.width(56.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        IconButton(
                            onClick = {
                                if (attachSizeIdx < attachSizeSteps.size - 1) {
                                    attachSizeIdx++
                                    desktopRepeat?.setMaxAttachmentBytes(attachSizeSteps[attachSizeIdx].first)
                                }
                            },
                            modifier = Modifier.size(32.dp),
                            enabled = attachSizeIdx < attachSizeSteps.size - 1
                        ) {
                            Icon(Icons.Default.Add, null,
                                modifier = Modifier.size(16.dp),
                                tint = if (attachSizeIdx < attachSizeSteps.size - 1) AppColors.textPrimary else AppColors.textHint)
                        }
                    }
                }
                if (syncStatus.isNotEmpty())
                    Text(syncStatus, style = AppType.caption, color = AppColors.primary,
                        modifier = Modifier.padding(top = 4.dp))
            } else {
                Text("Android 앱과 데이터를 동기화해요.", style = AppType.body, color = AppColors.textSecondary)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { showDropboxAuth = true }, modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    Text("Dropbox 연결하기", style = AppType.caption, color = Color.White)
                }
            }
        }

        // ── 구글 캘린더
        Box(Modifier.anchor("cal")) { GoogleCalendarSettings() }

        // 카테고리 이름 바꾸기 / 합치기
        catEdit?.let { name ->
            CategoryEditDialog(name, categories,
                onDismiss = { catEdit = null },
                onMove = { to ->
                    catEdit = null
                    scope.launch {
                        val n = vm.moveCategory(name, to)
                        syncManager.notifyChanged()
                        catInfo = "'$name' → '$to' · 항목 ${n}개를 옮겼어요"
                    }
                })
        }
        catBlockMsg?.let { msg ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { catBlockMsg = null },
                title = { Text("카테고리를 삭제할 수 없어요", style = AppType.title) },
                text = { Text(msg, style = AppType.body) },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { catBlockMsg = null }) { Text("확인") } }
            )
        }
        // ── 카테고리
        SettingsSection("CATEGORIES", Modifier.anchor("cat")) {
            if (categories.isNotEmpty()) {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()) {
                    categories.forEach { cat -> CategoryTile(cat, onClick = { catEdit = cat }) {
                        scope.launch {
                            val n = vm.categoryUsageCount(cat)
                            if (n > 0) catBlockMsg = "'$cat' 카테고리가 지정된 항목이 ${n}개 있어 삭제할 수 없어요.\n해당 항목의 카테고리를 먼저 바꾸거나 해제해 주세요."
                            else vm.deleteCategory(cat)
                        }
                    } }
                }
                Text("카테고리를 누르면 이름을 바꾸거나 다른 카테고리로 합칠 수 있어요" + (catInfo?.let { " · $it" } ?: ""),
                    style = AppType.caption, color = if (catInfo != null) AppColors.primary else AppColors.textHint,
                    modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(10.dp))
            }
            if (showAddCategory) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = newCatName,
                        onValueChange = { v -> if (v.length <= 10) { newCatName = v; catError = "" } },
                        placeholder = { Text("이름 (6자)", style = AppType.caption, color = AppColors.textHint) },
                        isError = catError.isNotEmpty(), modifier = Modifier.width(140.dp),
                        textStyle = AppType.body, singleLine = true, shape = RoundedCornerShape(6.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.primary, unfocusedBorderColor = AppColors.border))
                    Button(onClick = {
                        val t = newCatName.trim()
                        when {
                            t.isEmpty() -> catError = "이름 입력"
                            categories.contains(t) -> catError = "이미 있음"
                            else -> { vm.addCategory(t); newCatName = ""; showAddCategory = false }
                        }
                    }, modifier = Modifier.height(32.dp), shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text("추가", style = AppType.caption, color = Color.White)
                    }
                    TextButton(onClick = { showAddCategory = false; newCatName = ""; catError = "" },
                        modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("취소", style = AppType.caption)
                    }
                }
                if (catError.isNotEmpty())
                    Text(catError, style = AppType.caption, color = AppColors.danger, modifier = Modifier.padding(top = 2.dp))
            } else {
                OutlinedButton(onClick = { showAddCategory = true }, modifier = Modifier.height(30.dp),
                    shape = RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 10.dp),
                    border = ButtonDefaults.outlinedButtonBorder) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("카테고리 추가", style = AppType.caption)
                }
            }
        }

        // ── 반복 설정 (기능 6)
        if (repeatSettings != null) {
            Box(Modifier.anchor("repeat")) { RepeatSettingsSection(repeatSettings) }
        }

        // ── 기본보기 섹션
        if (repeatSettings != null) {
            Box(Modifier.anchor("view")) { ViewRangeSection(repeatSettings, vm) }
        }

        // ── 알림 섹션 (기본 켜짐)
        Box(Modifier.anchor("notify")) { NotifySettingsSection() }

        // ── EXPORT 섹션
        val ioScope = rememberCoroutineScope()
        var exportStatus by remember { mutableStateOf("") }
        var importStatus by remember { mutableStateOf("") }
        SettingsSection("EXPORT", Modifier.anchor("io")) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("CSV로 내보내기", style = AppType.body)
                    Text("할일/체크리스트/D-Day 전체를 .csv 파일로 저장", style = AppType.caption, color = AppColors.textSecondary)
                    if (exportStatus.isNotBlank()) Text(exportStatus, style = AppType.caption, color = AppColors.accent)
                }
                Button(onClick = {
                    if (taskRepo == null || checklistRepo == null || ddayRepo == null) return@Button
                    ioScope.launch(Dispatchers.IO) {
                        try {
                            val fmt = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US)
                            val filename = "ToDoMgr_${fmt.format(java.util.Date())}.csv"
                            val chooser = javax.swing.JFileChooser().apply {
                                dialogTitle = "저장 위치 선택"
                                fileFilter = javax.swing.filechooser.FileNameExtensionFilter("CSV 파일 (*.csv)", "csv")
                                selectedFile = java.io.File(filename)
                            }
                            val result = withContext(Dispatchers.Main) { chooser.showSaveDialog(null) }
                            if (result == javax.swing.JFileChooser.APPROVE_OPTION) {
                                val file = chooser.selectedFile.let {
                                    if (it.name.endsWith(".csv")) it else java.io.File(it.parentFile, "${it.name}.csv")
                                }
                                val tasks = taskRepo.getAll()
                                val cls   = checklistRepo.getAll()
                                val ddays = ddayRepo.getAll()
                                val memos = memoRepo?.getAll() ?: emptyList()
                                val items = cls.associate { cl -> cl.id to checklistRepo.getItems(cl.id) }
                                file.outputStream().use { out ->
                                    com.done.app.util.DesktopCsvExporter.export(
                                        com.done.app.util.DesktopCsvExporter.ExportData(tasks, cls, items, ddays, memos), out)
                                }
                                withContext(Dispatchers.Main) { exportStatus = "저장 완료: ${file.name}" }
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) { exportStatus = "오류: ${e.message}" }
                        }
                    }
                }, shape = RoundedCornerShape(8.dp)) {
                    Text("내보내기", style = AppType.caption)
                }
            }
        }

        // ── IMPORT 섹션
        SettingsSection("IMPORT") {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("CSV에서 가져오기", style = AppType.body)
                    Text("기존 데이터에 추가", style = AppType.caption, color = AppColors.textSecondary)
                    if (importStatus.isNotBlank()) Text(importStatus, style = AppType.caption, color = AppColors.accent)
                }
                Button(onClick = {
                    if (taskRepo == null || checklistRepo == null || ddayRepo == null) return@Button
                    ioScope.launch(Dispatchers.IO) {
                        try {
                            val chooser = javax.swing.JFileChooser().apply {
                                dialogTitle = "CSV 파일 선택"
                                fileFilter = javax.swing.filechooser.FileNameExtensionFilter("CSV 파일 (*.csv)", "csv")
                            }
                            val result = withContext(Dispatchers.Main) { chooser.showOpenDialog(null) }
                            if (result == javax.swing.JFileChooser.APPROVE_OPTION) {
                                val file = chooser.selectedFile
                                val parsed = file.inputStream().use { com.done.app.util.DesktopCsvImporter.parse(it) }

                                // vm.saveTask / saveNewChecklist 경로로 저장
                                // → 반복 날짜 계산, 미래 항목 사전 생성 등 모든 후처리 자동 적용
                                parsed.tasks.forEach { task ->
                                    withContext(Dispatchers.Main) { vm.saveTask(task) }
                                }
                                parsed.checklists.forEach { cl ->
                                    val subItems = parsed.checklistSubs[cl.id] ?: emptyList()
                                    withContext(Dispatchers.Main) { vm.saveNewChecklistWithItems(cl, subItems) }
                                }
                                // D-Day: dday 필드(yyyy-MM-dd)가 올바르면 dDayLabel()이 자동으로 D-XX 계산
                                parsed.ddays.forEach { ddayRepo.insert(it) }
                                parsed.memos.forEach { memoRepo?.insert(it) }

                                val total = parsed.tasks.size + parsed.checklists.size + parsed.ddays.size + parsed.memos.size
                                val msg = "가져오기 완료: ${total}건 추가" +
                                    if (parsed.skipped > 0) " (${parsed.skipped}건 건너뜀)" else ""
                                withContext(Dispatchers.Main) { importStatus = msg }
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) { importStatus = "오류: ${e.message}" }
                        }
                    }
                }, shape = RoundedCornerShape(8.dp)) {
                    Text("가져오기", style = AppType.caption)
                }
            }
        }

        // ── 앱 정보
        SettingsSection("ABOUT", Modifier.anchor("about")) {
            Text("ToDoMgr  v${System.getProperty("todomgr.version") ?: "dev"}", style = AppType.body, fontWeight = FontWeight.Medium)
            Text("by shchung", style = AppType.caption, color = AppColors.textSecondary)
            Text("Kotlin Multiplatform + Compose Desktop", style = AppType.caption, color = AppColors.textHint)
        }
    }

    if (showDropboxAuth) {
        DropboxAuthDialog(dropbox = syncManager.dropbox,
            onDismiss = { showDropboxAuth = false },
            onSuccess = {
                scope.launch {
                    dropboxEmail = syncManager.dropbox.getAccountEmail()
                    syncManager.syncFromDropbox()
                    syncStatus = "동기화 완료"
                }
            })
    }
    if (showScrollbar) {
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(scrollState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            style = defaultScrollbarStyle().copy(
                unhoverColor = AppColors.scrollbarThumb.copy(alpha = 0.5f),
                hoverColor   = AppColors.scrollbarThumb
            )
        )
    }
    } // Box
    } // Column
}

// ── 반복 설정 섹션 (기능 6)
@Composable
fun ViewRangeSection(rs: RepeatSettingsStore, vm: HomeViewModel) {
    var viewRange by remember { mutableStateOf(rs.getViewRange()) }

    SettingsSection("기본보기") {
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text("마감기간이 지정된 항목의 표시 범위",
                style = AppType.caption, color = AppColors.textSecondary)
            Spacer(Modifier.height(2.dp))
            listOf(
                "prev_next" to "전월1일-익월말  (전달 1일 ~ 다음달 말일 + 마감 없는 항목)",
                "this_year" to "올해만 (${java.time.LocalDate.now().year}년)  (1월 1일 ~ 12월 31일 + 마감 없는 항목)",
                "all"   to "전체  (마감일과 무관하게 모두 표시)"
            ).forEach { (key, label) ->
                Row(modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        viewRange = key
                        rs.setViewRange(key)
                        vm.setViewRange(key)
                    }
                    .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = viewRange == key,
                        onClick  = {
                            viewRange = key
                            rs.setViewRange(key)
                            vm.setViewRange(key)
                        },
                        colors = RadioButtonDefaults.colors(
                            selectedColor   = AppColors.primary,
                            unselectedColor = AppColors.textHint)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = AppType.body,
                        color = if (viewRange == key) AppColors.textPrimary else AppColors.textSecondary)
                }
            }
        }
    }
}


@Composable
fun RepeatSettingsSection(rs: RepeatSettingsStore) {
    // 로컬 상태 (prefs 값으로 초기화)
    var dailyCount   by remember { mutableStateOf(rs.getDailyCount()) }
    var weeklyCount  by remember { mutableStateOf(rs.getWeeklyCount()) }
    var monthlyCount by remember { mutableStateOf(rs.getMonthlyCount()) }
    var weeklyDay    by remember { mutableStateOf(rs.getWeeklyDay()) }
    var monthlyDay   by remember { mutableStateOf(rs.getMonthlyDay()) }

    SettingsSection("반복 설정") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

            // 매일 반복 횟수
            RepeatCountRow("매일 반복 횟수", dailyCount, 1, 31) { v ->
                dailyCount = v; rs.setDailyCount(v)
            }

            // 매주 반복 횟수 + 마감 요일
            RepeatCountRow("매주 반복 횟수", weeklyCount, 1, 52) { v ->
                weeklyCount = v; rs.setWeeklyCount(v)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("매주 마감 요일", style = AppType.label)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("MONDAY" to "월", "TUESDAY" to "화", "WEDNESDAY" to "수",
                           "THURSDAY" to "목", "FRIDAY" to "금", "SATURDAY" to "토", "SUNDAY" to "일")
                        .forEach { (key, label) ->
                            val sel = weeklyDay == key
                            FilterChip(selected = sel,
                                onClick = {
                                    val newVal = if (sel) "" else key
                                    weeklyDay = newVal; rs.setWeeklyDay(newVal)
                                },
                                label = { Text(label, style = AppType.caption,
                                    color = if (sel) Color.White else AppColors.textPrimary,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AppColors.primary,
                                    selectedLabelColor = Color.White,
                                    containerColor = AppColors.surfaceElevated,
                                    labelColor = AppColors.textPrimary),
                                modifier = Modifier.height(28.dp))
                        }
                }
                if (weeklyDay.isEmpty())
                    Text("선택 안 하면 저장 시점 기준 1주 후", style = AppType.caption, color = AppColors.textHint)
            }

            HorizontalDivider(color = AppColors.divider)

            // 매월 반복 횟수 + 마감일
            RepeatCountRow("매월 반복 횟수", monthlyCount, 1, 12) { v ->
                monthlyCount = v; rs.setMonthlyCount(v)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("매월 마감일", style = AppType.label)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("1" to "1일", "LAST" to "말일").forEach { (key, label) ->
                        val sel = monthlyDay == key
                        FilterChip(selected = sel,
                            onClick = {
                                val newVal = if (sel) "" else key
                                monthlyDay = newVal; rs.setMonthlyDay(newVal)
                            },
                            label = { Text(label, style = AppType.caption,
                                color = if (sel) Color.White else AppColors.textPrimary,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppColors.primary,
                                selectedLabelColor = Color.White,
                                containerColor = AppColors.surfaceElevated,
                                labelColor = AppColors.textPrimary),
                            modifier = Modifier.height(28.dp))
                    }
                }
                if (monthlyDay.isEmpty())
                    Text("선택 안 하면 저장 시점 기준 1개월 후", style = AppType.caption, color = AppColors.textHint)
            }
        }
    }
}

@Composable
fun RepeatCountRow(label: String, value: Int, min: Int, max: Int, onValueChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = AppType.body, modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (value > min) onValueChange(value - 1) },
                modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, null, modifier = Modifier.size(14.dp), tint = AppColors.textSecondary)
            }
            Text(value.toString(), style = AppType.body, fontWeight = FontWeight.Medium,
                modifier = Modifier.width(28.dp).wrapContentWidth(Alignment.CenterHorizontally))
            IconButton(onClick = { if (value < max) onValueChange(value + 1) },
                modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp), tint = AppColors.textSecondary)
            }
        }
    }
}

@Composable
fun CategoryTile(name: String, onClick: () -> Unit = {}, onDelete: () -> Unit) {
    Row(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(AppColors.primaryLight, RoundedCornerShape(6.dp))
        .clickable(onClick = onClick)
        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = AppType.body, color = AppColors.primary)
        Spacer(Modifier.width(2.dp))
        IconButton(onClick = onDelete, modifier = Modifier.size(20.dp)) {
            Icon(Icons.Default.Close, "삭제", modifier = Modifier.size(11.dp), tint = AppColors.primary)
        }
    }
}

@Composable
fun ThemeModeButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                    selected: Boolean, onClick: () -> Unit) {
    val bg     = if (selected) AppColors.primary else AppColors.surface
    val fg     = if (selected) Color.White else AppColors.textSecondary
    val border = if (selected) AppColors.primary else AppColors.border
    Row(modifier = Modifier
        .background(bg, RoundedCornerShape(8.dp))
        .border(1.dp, border, RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, modifier = Modifier.size(14.dp), tint = fg)
        Text(label, style = AppType.body, color = fg,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun SettingsSection(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier) {
        Text(title, style = AppType.label, color = AppColors.textSecondary,
            modifier = Modifier.padding(bottom = 6.dp))
        Card(modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = AppColors.surface),
            shape = RoundedCornerShape(8.dp),
            elevation = CardDefaults.cardElevation(0.dp),
            border = CardDefaults.outlinedCardBorder()) {
            Column(modifier = Modifier.padding(14.dp), content = content)
        }
    }
}


@Composable
fun GoogleCalendarSettings() {
    val gcal = remember { com.done.app.data.GoogleCalendar.service }
    val scope = rememberCoroutineScope()
    var clientId     by remember { mutableStateOf(gcal.clientId) }
    var clientSecret by remember { mutableStateOf(gcal.clientSecret) }
    var calendarId   by remember { mutableStateOf(gcal.calendarId) }
    var connected    by remember { mutableStateOf(gcal.isConnected) }
    var busy         by remember { mutableStateOf(false) }
    var message      by remember { mutableStateOf("") }
    var authUrl      by remember { mutableStateOf("") }

    fun saveFields() { gcal.clientId = clientId; gcal.clientSecret = clientSecret; gcal.calendarId = calendarId }

    SettingsSection("구글 캘린더") {
        if (connected) {
            Text("연결됨 · 할일 패널의 '구글 캘린더에 등록'으로 일정을 만들고 수정해요.",
                style = AppType.body, color = AppColors.textSecondary)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = calendarId, onValueChange = { calendarId = it; gcal.calendarId = it },
                label = { Text("캘린더 ID (기본: primary)", style = AppType.caption) },
                singleLine = true, textStyle = AppType.body, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { gcal.disconnect(); connected = false; message = "연결을 해제했어요" },
                modifier = Modifier.height(32.dp), shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)) {
                Text("연결 해제", style = AppType.caption)
            }
        } else {
            Text("구글 Cloud 콘솔에서 만든 '데스크톱 앱' OAuth 클라이언트를 입력한 뒤 연결하세요.",
                style = AppType.body, color = AppColors.textSecondary)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = clientId, onValueChange = { clientId = it },
                label = { Text("클라이언트 ID", style = AppType.caption) },
                singleLine = true, textStyle = AppType.body, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = clientSecret, onValueChange = { clientSecret = it },
                label = { Text("클라이언트 보안 비밀", style = AppType.caption) },
                singleLine = true, textStyle = AppType.body,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = calendarId, onValueChange = { calendarId = it },
                label = { Text("캘린더 ID (기본: primary)", style = AppType.caption) },
                singleLine = true, textStyle = AppType.body, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                saveFields(); busy = true; message = "브라우저에서 구글 로그인을 완료해주세요…"
                scope.launch {
                    val err = gcal.connect { authUrl = it }
                    busy = false
                    connected = gcal.isConnected
                    message = err ?: "연결됐어요"
                    if (err == null) authUrl = ""
                }
            }, enabled = !busy && clientId.isNotBlank() && clientSecret.isNotBlank(),
                modifier = Modifier.height(32.dp), shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)) {
                Text(if (busy) "연결 중…" else "구글 계정 연결", style = AppType.caption, color = Color.White)
            }
        }
        if (message.isNotEmpty())
            Text(message, style = AppType.caption, color = AppColors.primary, modifier = Modifier.padding(top = 6.dp))
        if (authUrl.isNotEmpty() && !connected) {
            TextButton(onClick = {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard
                    .setContents(java.awt.datatransfer.StringSelection(authUrl), null)
                message = "로그인 주소를 복사했어요. 브라우저에 붙여 넣어 열어주세요"
            }) { Text("로그인 주소 복사", style = AppType.caption) }
        }
    }
}


/** 알림 설정: 미완료 알림(매일 정한 시각) · 마감 알림(마감 30분 전) — 앱이 실행 중(트레이 포함)일 때 동작 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotifySettingsSection() {
    val ns = com.done.app.data.DesktopNotifySettings
    var daily by remember { mutableStateOf(ns.dailyEnabled) }
    var due by remember { mutableStateOf(ns.dueEnabled) }
    var dailyTime by remember { mutableStateOf("%02d:%02d".format(ns.dailyHour, ns.dailyMinute)) }
    SettingsSection("알림") {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("미완료 알림", style = AppType.body)
                Text("매일 정한 시각에 오늘 남은 할 일·체크리스트가 있으면 트레이 아이콘이 깜빡이고 메뉴에 개수가 표시돼요",
                    style = AppType.caption, color = AppColors.textSecondary)
            }
            Switch(checked = daily, onCheckedChange = { daily = it; ns.dailyEnabled = it },
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AppColors.primary))
        }
        if (daily) {
            TimePickerField(value = dailyTime, onValueChange = { v ->
                if (v.isNotBlank()) {
                    dailyTime = v
                    ns.dailyHour = v.substringBefore(":").toIntOrNull() ?: 20
                    ns.dailyMinute = v.substringAfter(":").toIntOrNull() ?: 0
                    ns.lastDailyDate = ""   // 시각을 바꾸면 오늘 다시 알릴 수 있게
                }
            }, modifier = Modifier.width(240.dp))
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = AppColors.divider)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("마감 알림", style = AppType.body)
                Text("마감 시간이 정해진 할 일·체크리스트를 고른 가장 이른 시점부터 트레이에 표시해요",
                    style = AppType.caption, color = AppColors.textSecondary)
            }
            Switch(checked = due, onCheckedChange = { due = it; ns.dueEnabled = it },
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AppColors.primary))
        }
        // 마감 알림 시점 (여러 개 선택, 최소 1개)
        var offs by remember { mutableStateOf(ns.dueOffsets) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ns.ALL_OFFSETS.forEach { o ->
                val sel = o in offs
                Box(Modifier.clip(RoundedCornerShape(6.dp))
                    .background(if (sel && due) AppColors.primary else AppColors.surface)
                    .border(1.dp, if (sel) AppColors.primary else AppColors.border, RoundedCornerShape(6.dp))
                    .clickable(enabled = due) {
                        val n = if (sel) (if (offs.size > 1) offs - o else offs) else offs + o
                        offs = n; ns.dueOffsets = n
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(when { o == 60 -> "1시간 전"; o == 0 -> "마감시"; o < 0 -> "지연시"; else -> "${o}분 전" },
                        style = AppType.caption,
                        color = if (sel && due) Color.White else if (due) AppColors.textSecondary else AppColors.textHint)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = AppColors.divider)
        Spacer(Modifier.height(4.dp))
        // 알림 창 (화면 구석 카드)
        var popup by remember { mutableStateOf(ns.popupEnabled) }
        val isWin = remember { System.getProperty("os.name").contains("Windows", ignoreCase = true) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("알림 창", style = AppType.body)
                Text(if (isWin) "알림 시점이 되면 화면 오른쪽 아래(작업표시줄 위)에 작은 창을 띄워요. 완료·30분 후·열기를 바로 누를 수 있어요"
                     else "알림 시점이 되면 화면 오른쪽 위에 작은 창을 띄워요. 완료·30분 후·열기를 바로 누를 수 있어요",
                    style = AppType.caption, color = AppColors.textSecondary)
            }
            Switch(checked = popup, onCheckedChange = { popup = it; ns.popupEnabled = it },
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AppColors.primary))
        }
        if (isWin) {
            // 창 닫기 동작 (Windows): 트레이로 숨기면 작업표시줄 아이콘이 없어져 배지가 안 보임
            var toTray by remember { mutableStateOf(ns.closeToTray) }
            Spacer(Modifier.height(4.dp))
            Text("창 닫기(✕) 동작", style = AppType.body)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                listOf(true to "트레이로 숨기기", false to "작업표시줄로 최소화").forEach { (v, label) ->
                    val sel = toTray == v
                    Box(Modifier.clip(RoundedCornerShape(6.dp))
                        .background(if (sel) AppColors.primary else AppColors.surface)
                        .border(1.dp, if (sel) AppColors.primary else AppColors.border, RoundedCornerShape(6.dp))
                        .clickable { toTray = v; ns.closeToTray = v }
                        .padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(label, style = AppType.caption, color = if (sel) Color.White else AppColors.textSecondary)
                    }
                }
            }
            Text("작업표시줄로 최소화하면 작업표시줄 아이콘에 알림 개수 배지가 붙고 새 알림 때 깜빡여요",
                style = AppType.caption, color = AppColors.textHint)
        }
    }
}

/** 카테고리 이름 바꾸기 / 다른 카테고리로 합치기 — 모든 항목(반복·잠긴 항목 포함)을 옮기고 원래 카테고리는 삭제 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryEditDialog(name: String, categories: List<String>, onDismiss: () -> Unit, onMove: (String) -> Unit) {
    var newName by remember { mutableStateOf(name) }
    var mergeTo by remember { mutableStateOf<String?>(null) }
    val others = categories.filter { it != name }
    val renameTarget = newName.trim()
    val isMerge = mergeTo != null || (renameTarget != name && renameTarget in categories)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("'$name' 카테고리", style = AppType.title) },
        text = {
            Column(Modifier.width(320.dp)) {
                Text("이름 바꾸기", style = AppType.label, color = AppColors.textHint)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(32.dp)
                    .background(AppColors.surface, RoundedCornerShape(6.dp))
                    .border(1.dp, if (mergeTo == null) AppColors.primary else AppColors.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = newName, onValueChange = { newName = it.take(6); mergeTo = null }, singleLine = true,
                        textStyle = AppType.caption.copy(color = AppColors.textPrimary),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.primary),
                        modifier = Modifier.fillMaxWidth())
                }
                if (others.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("또는 다른 카테고리로 합치기", style = AppType.label, color = AppColors.textHint)
                    Spacer(Modifier.height(4.dp))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        others.forEach { c ->
                            val on = mergeTo == c
                            Box(Modifier.clip(RoundedCornerShape(14.dp))
                                .background(if (on) AppColors.primary else AppColors.surface)
                                .border(1.dp, if (on) AppColors.primary else AppColors.border, RoundedCornerShape(14.dp))
                                .clickable { mergeTo = if (on) null else c }
                                .padding(horizontal = 12.dp, vertical = 5.dp)) {
                                Text(c, style = AppType.caption, color = if (on) Color.White else AppColors.textPrimary)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(if (isMerge) "'$name'의 모든 항목을 '${mergeTo ?: renameTarget}'(으)로 옮기고 '$name'은 지워요 (반복·잠긴 항목 포함)"
                     else "모든 항목의 카테고리 이름이 함께 바뀌어요",
                    style = AppType.caption, color = AppColors.textSecondary)
            }
        },
        confirmButton = {
            val target = mergeTo ?: renameTarget
            androidx.compose.material3.Button(onClick = { onMove(target) },
                enabled = target.isNotEmpty() && target != name) {
                Text(if (isMerge) "합치기" else "바꾸기", style = AppType.caption)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("취소", style = AppType.caption) } }
    )
}
