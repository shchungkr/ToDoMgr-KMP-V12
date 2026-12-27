package com.done.app

import androidx.compose.ui.input.key.*
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.done.app.data.*
import com.done.app.db.AppDatabase
import com.done.app.ui.App
import com.done.app.viewmodel.HomeViewModel
import kotlinx.coroutines.*
import java.awt.Dimension
import java.io.File
import java.util.Properties

fun main() {
    val appDir = when {
        System.getProperty("os.name").contains("Windows", ignoreCase = true) ->
            File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "ToDoMgr")
        System.getProperty("os.name").contains("Mac", ignoreCase = true) ->
            File(System.getProperty("user.home"), "Library/Application Support/ToDoMgr")
        else ->
            File(System.getProperty("user.home"), ".todomgr")
    }.also { it.mkdirs() }

    // ── 중복 실행 방지 (파일 락) ──────────────────────────
    val lockFile = File(appDir, ".instance.lock")
    val lockChannel = java.io.RandomAccessFile(lockFile, "rw").channel
    val lock = runCatching { lockChannel.tryLock() }.getOrNull()
    if (lock == null) {
        // 이미 다른 인스턴스가 실행 중 → 사용자에게 알리고 종료
        javax.swing.SwingUtilities.invokeAndWait {
            javax.swing.JOptionPane.showMessageDialog(
                null,
                "ToDoMgr가 이미 실행 중입니다.",
                "ToDoMgr",
                javax.swing.JOptionPane.INFORMATION_MESSAGE
            )
        }
        return
    }
    // JVM 종료 시 락 파일 정리 (정상 종료 시)
    Runtime.getRuntime().addShutdownHook(Thread {
        runCatching { lock.release() }
        runCatching { lockChannel.close() }
        runCatching { lockFile.delete() }
    })
    // ────────────────────────────────────────────────────

    runApp(appDir)
}

// ── 오류 기록: appDir/error.log 에 시각과 스택트레이스를 남김 (최근 1MB 유지)
private fun logError(appDir: File, where: String, e: Throwable) {
    runCatching {
        val f = File(appDir, "error.log")
        if (f.exists() && f.length() > 1_000_000L) f.writeText("")
        val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
        f.appendText("==== ${java.time.LocalDateTime.now()} [$where] (v${appVersion()})\n$sw\n")
    }
}
private fun appVersion(): String = System.getProperty("todomgr.version") ?: "?"

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun runApp(appDir: File) {
    // ※ DB·저장소·동기화 등 초기화는 화면(application) 밖에서 한 번만 실행.
    //   (화면 상태가 바뀌어 다시 그려질 때마다 초기화가 반복되면 화면이 깜빡이고 연결이 새로 생김)

    val dbFile = File(appDir, "todo.db")
    val isNew  = !dbFile.exists()

    val driver = JdbcSqliteDriver(
        url = "jdbc:sqlite:${dbFile.absolutePath}",
        properties = Properties().also { it["foreign_keys"] = "true" }
    )
    if (isNew) {
        AppDatabase.Schema.create(driver)
    } else {
        // 기존 DB에 없는 컬럼 추가 (스키마 마이그레이션)
        try {
            driver.execute(null, "ALTER TABLE checklists ADD COLUMN repeatGroupId INTEGER", 0)
        } catch (_: Exception) { /* 이미 존재하면 무시 */ }
        try {
            driver.execute(null, "ALTER TABLE tasks ADD COLUMN repeatGroupId INTEGER", 0)
        } catch (_: Exception) { /* 이미 존재하면 무시 */ }
        // updatedAt 컬럼 추가 (없을 때만)
        try { driver.execute(null, "ALTER TABLE tasks ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { /* 이미 존재 */ }
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { /* 이미 존재 */ }
        // updatedAt = 0인 기존 항목을 createdAt으로 초기화 (항상 실행)
        try { driver.execute(null, "UPDATE tasks SET updatedAt = createdAt WHERE updatedAt = 0", 0)
        } catch (_: Exception) { }
        try { driver.execute(null, "UPDATE checklists SET updatedAt = createdAt WHERE updatedAt = 0", 0)
        } catch (_: Exception) { }
        // ddays 테이블 생성
        try { driver.execute(null, """
            CREATE TABLE IF NOT EXISTS ddays (
                id INTEGER PRIMARY KEY NOT NULL,
                title TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                dday TEXT NOT NULL,
                category TEXT,
                isDone INTEGER NOT NULL DEFAULT 0,
                createdAt INTEGER NOT NULL DEFAULT 0,
                updatedAt INTEGER NOT NULL DEFAULT 0,
                completedAt INTEGER,
                isLocked INTEGER NOT NULL DEFAULT 0
            )""".trimIndent(), 0)
        } catch (_: Exception) { }
        // completedAt 컬럼 추가
        try { driver.execute(null, "ALTER TABLE tasks ADD COLUMN completedAt INTEGER", 0)
        } catch (_: Exception) { }
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN completedAt INTEGER", 0)
        } catch (_: Exception) { }
        // startDate 컬럼 추가
        try { driver.execute(null, "ALTER TABLE tasks ADD COLUMN startDate TEXT", 0)
        } catch (_: Exception) { }
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN startDate TEXT", 0)
        } catch (_: Exception) { }
        // isLocked 컬럼 추가 (v1.3 신규)
        // 구글 캘린더에 표시 (할일·체크리스트)
        try { driver.execute(null, "ALTER TABLE tasks ADD COLUMN showInCalendar INTEGER NOT NULL DEFAULT 0", 0) } catch (_: Exception) {}
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN showInCalendar INTEGER NOT NULL DEFAULT 0", 0) } catch (_: Exception) {}
        try { driver.execute(null, "ALTER TABLE tasks ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { }
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { }
        // googleEventId 컬럼 추가 (구글 캘린더 연동) — .sq 선언 순서상 맨 끝이므로 ALTER와 일치
        try { driver.execute(null, "ALTER TABLE tasks ADD COLUMN googleEventId TEXT", 0)
        } catch (_: Exception) { }
        try { driver.execute(null, "ALTER TABLE ddays ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { }
        try { driver.execute(null, "ALTER TABLE memos ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { }

        // note 컬럼 추가 (체크리스트 메모)
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN note TEXT NOT NULL DEFAULT ''", 0)
        } catch (_: Exception) { }

        // [v15] checklists 물리 컬럼 순서 정규화
        // 구버전 DB는 note가 ALTER로 맨 끝에 추가되어 .sq 선언 순서(3번째)와 어긋남.
        // 위치 기반 INSERT / SELECT * 는 인덱스로 매핑되므로 순서가 다르면 필드가 한 칸씩 밀려
        // 저장/표시된다 (과거 note→dueDate, dueDate→category, createdAt=1, startDate=밀리초 오염의 원인).
        try {
            val thirdCol = driver.executeQuery(null,
                "SELECT name FROM pragma_table_info('checklists') WHERE cid = 2",
                { cursor ->
                    app.cash.sqldelight.db.QueryResult.Value(
                        if (cursor.next().value) cursor.getString(0) else null)
                }, 0, null).value
            if (thirdCol != null && thirdCol != "note") {
                driver.execute(null, "PRAGMA foreign_keys=OFF", 0)
                driver.execute(null, """
                    CREATE TABLE checklists_new (
                        id INTEGER PRIMARY KEY NOT NULL,
                        title TEXT NOT NULL,
                        note TEXT NOT NULL DEFAULT '',
                        dueDate TEXT,
                        category TEXT,
                        repeat TEXT NOT NULL DEFAULT 'NONE',
                        isDone INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL,
                        repeatGroupId INTEGER,
                        updatedAt INTEGER NOT NULL DEFAULT 0,
                        completedAt INTEGER,
                        startDate TEXT,
                        isLocked INTEGER NOT NULL DEFAULT 0
                    )""".trimIndent(), 0)
                driver.execute(null, """
                    INSERT INTO checklists_new (id, title, note, dueDate, category, repeat, isDone,
                        createdAt, repeatGroupId, updatedAt, completedAt, startDate, isLocked)
                    SELECT id, title, note, dueDate, category, repeat, isDone,
                        createdAt, repeatGroupId, updatedAt, completedAt, startDate, isLocked
                    FROM checklists""".trimIndent(), 0)
                driver.execute(null, "DROP TABLE checklists", 0)
                driver.execute(null, "ALTER TABLE checklists_new RENAME TO checklists", 0)
                driver.execute(null, "PRAGMA foreign_keys=ON", 0)
            }
        } catch (_: Exception) { }

        // repeatNextWeek 컬럼 추가 (주간운동 차주반복) — .sq 선언 순서상 맨 끝이므로 ALTER와 일치
        // (위 물리 순서 정규화 이후에 실행해야 재구성 테이블에도 안전)
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN repeatNextWeek INTEGER NOT NULL DEFAULT 0", 0)
        } catch (_: Exception) { }
        // dueTime 컬럼 추가 (체크리스트 마감 시간) — .sq 선언 순서상 repeatNextWeek 다음, 맨 끝
        try { driver.execute(null, "ALTER TABLE checklists ADD COLUMN dueTime TEXT", 0)
        } catch (_: Exception) { }

        // memo 컬럼 추가 (하위항목 짧은 메모)
        try { driver.execute(null, "ALTER TABLE checklist_items ADD COLUMN memo TEXT", 0)
        } catch (_: Exception) { }
        // attachments 테이블 생성
        try { driver.execute(null, """
            CREATE TABLE IF NOT EXISTS attachments (
                id TEXT PRIMARY KEY NOT NULL,
                ownerType TEXT NOT NULL,
                ownerId INTEGER NOT NULL,
                fileName TEXT NOT NULL,
                localPath TEXT NOT NULL,
                dropboxPath TEXT,
                mimeType TEXT NOT NULL DEFAULT '',
                fileSize INTEGER NOT NULL DEFAULT 0,
                uploadState TEXT NOT NULL DEFAULT 'pending',
                createdAt INTEGER NOT NULL
            )""".trimIndent(), 0)
        } catch (_: Exception) { }
        // deleted_log 테이블 마이그레이션
        try {
            driver.execute(null, """
                CREATE TABLE IF NOT EXISTS deleted_log (
                    id INTEGER PRIMARY KEY NOT NULL,
                    type TEXT NOT NULL,
                    deletedAt INTEGER NOT NULL DEFAULT 0
                )
            """.trimIndent(), 0)
        } catch (_: Exception) { /* 이미 존재하면 무시 */ }
        // ddays 일정 컬럼 추가 — .sq 선언 순서(맨 끝)와 일치
        for (col in listOf("isEvent INTEGER NOT NULL DEFAULT 0", "startDate TEXT", "startTime TEXT",
                           "endTime TEXT", "googleEventId TEXT", "timeZone TEXT")) {
            try { driver.execute(null, "ALTER TABLE ddays ADD COLUMN $col", 0) } catch (_: Exception) { }
        }
        // memos 테이블 생성
        try { driver.execute(null, """
            CREATE TABLE IF NOT EXISTS memos (
                id INTEGER PRIMARY KEY NOT NULL,
                body TEXT NOT NULL DEFAULT '',
                category TEXT,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                isLocked INTEGER NOT NULL DEFAULT 0
            )""".trimIndent(), 0)
        } catch (_: Exception) { }
    }

    val db             = AppDatabase(driver)
    val repeatSettings = DesktopRepeatSettings()
    val taskRepo       = DesktopTaskRepository(db, repeatSettings)
    val checklistRepo  = DesktopChecklistRepository(db, repeatSettings)
    val ddayRepo       = DesktopDDayRepository(db)
    val memoRepo       = DesktopMemoRepository(db)
    val categoryRepo   = DesktopCategoryRepository(db)
    val vm             = HomeViewModel(taskRepo, checklistRepo, ddayRepo, categoryRepo, repeatSettings, memoRepo = memoRepo)
    // 휴지통: 삭제한 항목을 30일 보관 (이 기기에만 저장)
    val trashStore     = com.done.app.data.TrashStore(File(appDir, "trash.json"), taskRepo, checklistRepo, ddayRepo, memoRepo)
    vm.trashSink       = trashStore
    vm.bulkRestore     = { keys -> trashStore.restoreBySrc(keys) }   // 일괄 삭제 되돌리기
    // 일정 → 구글 캘린더 반영 (연결돼 있을 때만). 성공하면 구글 일정 ID 를 일정에 기록
    vm.eventCalendarPush = { d, onDone, onFail ->
        val gcal = com.done.app.data.GoogleCalendar.service
        if (gcal.isConnected) {
            com.done.app.data.GoogleCalendar.appScope.launch {
                gcal.upsertEvent(d).onSuccess { gid ->
                    if (gid != d.googleEventId) { vm.linkDDayGoogleEvent(d.id, gid).join(); onDone() }
                }.onFailure { onFail(it.message ?: "알 수 없는 오류") }
            }
        }
    }

    val tokenFile      = File(appDir, "dropbox_token.txt")
    val attachDir      = File(appDir, "attachments").also { it.mkdirs() }
    val dropbox        = DesktopDropboxService(tokenFile)
    val attachmentRepo = DesktopAttachmentRepository(db, attachDir)
    val syncManager    = DesktopSyncManager(dropbox, taskRepo, checklistRepo, categoryRepo, ddayRepo, memoRepo, attachmentRepo, repeatSettings)
    syncManager.startAutoWatch()   // 어떤 경로로 바뀌든 DB 가 바뀌면 업로드 예약 (안전망)
    syncManager.trashStore = trashStore

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // B안: 이전 종료 시 업로드 실패했으면 시작 시 재시도
    val prefs = java.util.prefs.Preferences.userRoot().node("com/done/todomgr/repeat")
    val pendingUpload = prefs.getBoolean("pending_upload", false)

    if (dropbox.initFromSavedToken()) {
        appScope.launch {
            syncManager.syncFromDropbox()
            syncManager.lastDownloadTime = System.currentTimeMillis()  // 시작 시 쿨다운 초기화
            // 이전 종료 시 업로드 미완료분 재시도
            if (pendingUpload) syncManager.syncToDropbox()   // 성공하면 플래그는 syncManager 가 지움
        }
    }

    // 제목 자동완성 후보: 할일 ○ · 체크리스트 ☰ · 일정/D-Day ▣
    com.done.app.ui.TitleSuggestDesktop.loader = {
        taskRepo.getAll().map { (it.title to '○') to (it.updatedAt to it.category) } +
        checklistRepo.getAll().map { (it.title to '☰') to (it.updatedAt to it.category) } +
        ddayRepo.getAll().map { (it.title to '▣') to (it.updatedAt to it.category) }
    }
    com.done.app.ui.TitleSuggestDesktop.itemLoader = {
        checklistRepo.getAllItemsFlow().first().map { it.title to it.id }
    }
    // 구글 캘린더 연결(재연결) 직후·수동 동기화 때: 앱에만 있던 일정을 바로 올림
    com.done.app.data.GoogleCalendar.onConnected = {
        appScope.launch {
            runCatching { syncManager.syncFromDropbox() }   // 다른 기기가 이미 올린 건 연결 id 먼저 받기
            ddayRepo.getAll().filter { it.isEvent && it.googleEventId == null }
                .forEach { d -> vm.pushEventToCalendar(d) { appScope.launch { syncManager.notifyChanged() } } }
            syncManager.mirrorCalendar()   // 캘린더에 표시할 할일·체크리스트도 반영
        }
    }
    // 바로잡기: 날짜가 오늘 이후인데 완료로 남은 D-Day·일정(예전 날짜로 자동 완료된 뒤 날짜를 바꾼 경우) → 완료 해제
    appScope.launch {
        val today = java.time.LocalDate.now().toString()
        val wrong = ddayRepo.getAll().filter { it.isDone && it.dday >= today }
        wrong.forEach { ddayRepo.update(it) }   // update 가 완료를 풀어 줌
        if (wrong.isNotEmpty()) syncManager.notifyChanged()
    }
    // 캘린더에 아직 못 올린 일정이 있으면 시작 후 재시도 (연결돼 있을 때만)
    // (재연결 직후에도 반영되도록 5분마다 반복)
    appScope.launch {
        delay(5000L)
        while (isActive) {
            if (com.done.app.data.GoogleCalendar.service.isConnected) {
                // 다른 기기가 이미 올린 일정이면 연결 id 를 먼저 받아 와서 중복으로 올리지 않도록
                runCatching { syncManager.syncFromDropbox() }
                val recent = System.currentTimeMillis() - 10 * 60 * 1000L
                ddayRepo.getAll().filter { it.isEvent && it.googleEventId == null && it.updatedAt < recent }
                    .forEach { d -> vm.pushEventToCalendar(d) { } }
                syncManager.mirrorCalendar()   // 할일·체크리스트 표시도 (바뀐 것만)
            }
            delay(5 * 60 * 1000L)
        }
    }

    appScope.launch {
        while (isActive) {
            delay(5 * 60 * 1000L)
            // 안전망: 못 올린 변경이 있을 때만, 받아서 합친 뒤 올림 (바뀐 게 없으면 Dropbox 를 건드리지 않음)
            if (dropbox.isInitialized()) syncManager.uploadIfPending()
        }
    }

    var errorDialogOpen = false
    val notifier = DesktopNotifier(taskRepo, checklistRepo)

    application {
    // 정상 종료 처리 (동기화 업로드 후 종료) — 창 닫기와 오류 안내창의 [종료]에서 공용
    fun closeApp() {
            if (dropbox.isInitialized()) {
                val success = runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(5000L) {
                        syncManager.uploadIfPending()    // 못 올린 변경만, 받아서 합친 뒤 올림. 실패도 false
                    } ?: false  // 타임아웃 시 false
                }
                // 업로드 실패(타임아웃)면 플래그 저장 → 다음 시작 시 재시도
                prefs.putBoolean("pending_upload", !success)
            } else {
                prefs.putBoolean("pending_upload", false)
            }
            appScope.cancel()
            exitApplication()
    }

    // 백그라운드 스레드에서 처리되지 않은 오류는 기록만 하고 앱은 계속 실행
    Thread.setDefaultUncaughtExceptionHandler { t, e -> logError(appDir, "thread:${t.name}", e) }

    // 화면(클릭·포커스·그리기) 처리 중 오류: 기본 동작은 앱 종료 → 기록 후 재시작 권장 안내로 대체
    val windowExceptionHandlerFactory = androidx.compose.runtime.remember { androidx.compose.ui.window.WindowExceptionHandlerFactory { _ ->
        androidx.compose.ui.window.WindowExceptionHandler { e ->
            logError(appDir, "ui", e)
            if (!errorDialogOpen) {
                errorDialogOpen = true
                javax.swing.SwingUtilities.invokeLater {
                    val choice = javax.swing.JOptionPane.showOptionDialog(
                        null,
                        "화면 처리 중 오류가 발생했습니다.\n" +
                            "저장된 데이터는 안전하지만, 입력 중이던 내용은 반영되지 않았을 수 있습니다.\n" +
                            "화면이 정상 동작하지 않을 수 있으니 앱을 재시작하는 것을 권장합니다.\n\n" +
                            "오류 기록: ${File(appDir, "error.log").absolutePath}",
                        "ToDoMgr 오류",
                        javax.swing.JOptionPane.YES_NO_OPTION,
                        javax.swing.JOptionPane.WARNING_MESSAGE,
                        null,
                        arrayOf("종료 (동기화 후)", "계속 사용"),
                        "종료 (동기화 후)"
                    )
                    errorDialogOpen = false
                    if (choice == 0) closeApp()
                }
            }
        }
    } }

    // ── 트레이 (macOS 메뉴 막대 / Windows 작업표시줄 알림 영역)
    //   창을 닫으면 앱은 트레이에 남아 알림을 계속 보내고, 트레이 메뉴의 [종료]로 완전히 끝낸다.
    //   트레이를 지원하지 않는 환경에서는 예전처럼 창을 닫으면 종료.
    val traySupported = androidx.compose.ui.window.isTraySupported
    var windowVisible by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
    val trayState = androidx.compose.ui.window.rememberTrayState()
    // ── 마감·지연 알림은 트레이로만 (배지·깜빡임·메뉴). 상태 변화는 TrayHost 안에서만 다시 그려짐
    val isWinOs = androidx.compose.runtime.remember { System.getProperty("os.name").contains("Windows", ignoreCase = true) }
    val winState = rememberWindowState(width = 900.dp, height = 680.dp)
    // 창 열기: 트레이로 숨겼든 작업표시줄로 최소화했든 앞으로 꺼냄
    val openWindow: () -> Unit = { windowVisible = true; winState.isMinimized = false }
    val completeItem: (TrayItem) -> Unit = { it ->
        appScope.launch {
            if (it.key.startsWith("t:")) taskRepo.getAll().firstOrNull { t -> t.id == it.id }?.let { t -> if (!t.isDone) vm.toggleTask(t).join() }
            else checklistRepo.getAll().firstOrNull { c -> c.id == it.id }?.let { c -> if (!c.isDone) vm.toggleChecklist(c).join() }
            syncManager.notifyChanged()
            notifier.recheckSoon()
        }
    }
    if (traySupported) TrayHost(trayState, notifier,
        onOpen = openWindow, onQuit = { closeApp() },
        onComplete = completeItem)
    // 알림 창 (화면 구석 카드) — 트레이가 숨겨져 있어도 보이도록
    com.done.app.ui.AlertPopupHost(notifier, onOpen = openWindow, onComplete = completeItem)
    // 알림 계산 (앱 실행 중에만 동작)
    androidx.compose.runtime.LaunchedEffect(Unit) {
        notifier.start(appScope)
        // macOS: 창을 트레이로 숨긴 뒤 Dock 아이콘을 누르면 다시 열기
        runCatching {
            java.awt.Desktop.getDesktop().addAppEventListener(
                java.awt.desktop.AppReopenedListener { openWindow() })
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides windowExceptionHandlerFactory
    ) {
    Window(
        onCloseRequest = {
            when {
                // Windows 에서 "작업표시줄로 최소화"를 고른 경우: 작업표시줄 아이콘에 배지·깜빡임이 보이도록
                isWinOs && !DesktopNotifySettings.closeToTray -> winState.isMinimized = true
                traySupported -> windowVisible = false
                else -> closeApp()
            }
        },
        visible = windowVisible,
        title = "To Do Manager",
        state = winState,
        // F5 / Ctrl+R (맥 ⌘R): 받기는 항상(1분 제한 없음), 올리기는 못 올린 변경이 있을 때만
        onPreviewKeyEvent = { e ->
            val refresh = e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                (e.key == androidx.compose.ui.input.key.Key.F5 ||
                 (e.key == androidx.compose.ui.input.key.Key.R && (e.isCtrlPressed || e.isMetaPressed) && !e.isShiftPressed && !e.isAltPressed))
            if (refresh && dropbox.isInitialized()) {
                appScope.launch {
                    syncManager.syncNow()
                    // 구글 캘린더: 연결돼 있으면 못 올린 일정 올리기 (하단 동기화 버튼과 같음, 연결 안내 창은 띄우지 않음)
                    if (com.done.app.data.GoogleCalendar.service.isConnected) com.done.app.data.GoogleCalendar.onConnected?.invoke()
                }
            }
            refresh
        }
    ) {
        // Windows 작업표시줄 아이콘: 알림 개수 배지 + 새 알림 때 깜빡임
        if (isWinOs) TaskbarAttention(window, notifier)
        // 다른 앱에 있다가 이 창으로 돌아오면(트레이에서 열기 포함) 한 번 내려받기 (1분 쿨다운)
        androidx.compose.runtime.DisposableEffect(window) {
            val l = object : java.awt.event.WindowAdapter() {
                override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                    appScope.launch { runCatching { syncManager.syncFromDropboxIfNeeded() } }
                }
            }
            window.addWindowFocusListener(l)
            onDispose { window.removeWindowFocusListener(l) }
        }
        val isMac = System.getProperty("os.name").contains("Mac", ignoreCase = true)
        val minW: Int
        val minH: Int
        if (isMac) {
            // macOS: Retina 배율 무관하게 논리 픽셀 기준 고정값 사용
            minW = 700; minH = 500
        } else {
            // Windows: 실제 DPI 읽어서 배율 적용
            val screenDpi = window.toolkit.screenResolution
            val dpiScale = (screenDpi / 96f).coerceAtLeast(1f)
            minW = (700 * dpiScale).toInt()
            minH = (500 * dpiScale).toInt()
        }
        window.minimumSize = Dimension(minW, minH)
        App(vm, categoryRepo, syncManager, repeatSettings, attachmentRepo,
            taskRepo = taskRepo, checklistRepo = checklistRepo, ddayRepo = ddayRepo, memoRepo = memoRepo,
            trashStore = trashStore)
    }
    }   // CompositionLocalProvider
    }   // application
}

/** 트레이 아이콘·배지·깜빡임·메뉴 (상태가 바뀌어도 이 부분만 다시 그려짐) */
@androidx.compose.runtime.Composable
private fun androidx.compose.ui.window.ApplicationScope.TrayHost(
    trayState: androidx.compose.ui.window.TrayState,
    notifier: DesktopNotifier,
    onOpen: () -> Unit,
    onQuit: () -> Unit,
    onComplete: (TrayItem) -> Unit
) {
    val trayStatus by notifier.status.collectAsState()
    val baseIcon = androidx.compose.runtime.remember { TrayIcons.base() }
    val isWin = androidx.compose.runtime.remember { System.getProperty("os.name").contains("Windows", ignoreCase = true) }
    // Windows: AWT 네이티브 메뉴는 한글이 네모로 나와서 Swing 메뉴(WinTrayMenu)로 대신 띄움.
    // 메뉴 내용은 매번 최신 상태로 만들도록 build 를 갱신
    if (isWin) {
        val hm = java.time.format.DateTimeFormatter.ofPattern("M.d(E) a h:mm", java.util.Locale.KOREAN)
        WinTrayMenu.build = {
            val e = mutableListOf<WinTrayMenu.Entry>()
            trayStatus.items.take(10).forEach { it ->
                val head = (if (it.overdue) "[지연] " else "[마감] ") + it.title.take(24) + "  (${it.due.format(hm)})"
                e += WinTrayMenu.Entry.Sub(head, listOf(
                    WinTrayMenu.Entry.Item("완료") { onComplete(it) },
                    WinTrayMenu.Entry.Item("30분 후 다시") { notifier.snooze(it.key) },
                    WinTrayMenu.Entry.Item("앱 열기", onOpen)))
            }
            if (trayStatus.items.size > 10) e += WinTrayMenu.Entry.Item("…외 ${trayStatus.items.size - 10}건 (앱에서 확인)", onOpen)
            trayStatus.todayLeft?.let { n -> e += WinTrayMenu.Entry.Item("오늘 남은 일 ${n}건", onOpen) }
            if (trayStatus.items.isNotEmpty() || trayStatus.todayLeft != null) e += WinTrayMenu.Entry.Separator
            e += WinTrayMenu.Entry.Item("열기", onOpen)
            e += WinTrayMenu.Entry.Separator
            e += WinTrayMenu.Entry.Item("종료", onQuit)
            e
        }
    }
    // 트레이 아이콘이 만들어진 뒤 붙임 (다시 그려질 때 네이티브 메뉴가 다시 붙으면 다시 떼어 냄)
    androidx.compose.runtime.SideEffect {
        if (isWin) runCatching {
            java.awt.SystemTray.getSystemTray().trayIcons.forEach { ti -> WinTrayMenu.attach(ti) }
        }
    }
    androidx.compose.runtime.LaunchedEffect(isWin) {
        if (!isWin) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        runCatching { java.awt.SystemTray.getSystemTray().trayIcons.forEach { ti -> WinTrayMenu.attach(ti) } }
    }
    var blinkOn by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(trayStatus.blinkSeq) {
        if (trayStatus.blinkSeq == 0) return@LaunchedEffect
        repeat(8) { blinkOn = !blinkOn; kotlinx.coroutines.delay(500) }   // 약 4초 깜빡임
        blinkOn = false
    }
    val badgeCount = trayStatus.badge
    val hasOverdue = trayStatus.items.any { it.overdue }
    val trayPainter = androidx.compose.runtime.remember(badgeCount, hasOverdue, blinkOn) {
        androidx.compose.ui.graphics.painter.BitmapPainter(
            TrayIcons.withBadge(baseIcon, if (blinkOn) 0 else badgeCount, hasOverdue, highlight = blinkOn))
    }
    // macOS Dock 아이콘에도 숫자 배지
    androidx.compose.runtime.LaunchedEffect(badgeCount) {
        runCatching {
            val tb = java.awt.Taskbar.getTaskbar()
            if (tb.isSupported(java.awt.Taskbar.Feature.ICON_BADGE_NUMBER))
                tb.setIconBadge(if (badgeCount > 0) badgeCount.toString() else null)
        }
    }
    val tip = buildString {
        append("To Do Manager")
        val od = trayStatus.items.count { it.overdue }; val soon = trayStatus.items.size - od
        if (od > 0) append(" · 지연 ${od}건")
        if (soon > 0) append(" · 마감 임박 ${soon}건")
        trayStatus.todayLeft?.let { append(" · 오늘 남은 일 ${it}건") }
    }
    Tray(
        icon = trayPainter,
        state = trayState,
        tooltip = tip,
        onAction = onOpen,
        menu = {
            if (isWin) return@Tray   // Windows 는 WinTrayMenu(Swing) 사용
            val hm = java.time.format.DateTimeFormatter.ofPattern("M.d(E) a h:mm", java.util.Locale.KOREAN)
            trayStatus.items.take(10).forEach { it ->
                // Windows 네이티브 메뉴는 컬러 이모지를 못 그려서 글자로 표시
                val head = (if (it.overdue) "⚠️ 지연 · " else "⏰ ") + it.title.take(24) + "  (${it.due.format(hm)})"
                Menu(head) {
                    Item("완료", onClick = { onComplete(it) })
                    Item("30분 후 다시", onClick = { notifier.snooze(it.key) })
                    Item("앱 열기", onClick = onOpen)
                }
            }
            if (trayStatus.items.size > 10) Item("…외 ${trayStatus.items.size - 10}건 (앱에서 확인)", onClick = onOpen)
            trayStatus.todayLeft?.let { n -> Item("오늘 남은 일 ${n}건", onClick = onOpen) }
            if (trayStatus.items.isNotEmpty() || trayStatus.todayLeft != null) Separator()
            Item("열기", onClick = onOpen)
            Separator()
            Item("종료", onClick = onQuit)
        }
    )
}

/** Windows 작업표시줄 아이콘에 빨간 숫자 배지(지연이 있으면 빨강, 아니면 주황) + 새 알림 때 깜빡임 */
@androidx.compose.runtime.Composable
private fun TaskbarAttention(window: java.awt.Window, notifier: DesktopNotifier) {
    val st by notifier.status.collectAsState()
    val n = st.badge
    val red = st.items.any { it.overdue }
    androidx.compose.runtime.LaunchedEffect(n, red) {
        runCatching {
            val tb = java.awt.Taskbar.getTaskbar()
            if (tb.isSupported(java.awt.Taskbar.Feature.ICON_BADGE_IMAGE_WINDOW))
                tb.setWindowIconBadge(window, if (n > 0) badgeImage(n, red) else null)
        }
    }
    androidx.compose.runtime.LaunchedEffect(st.blinkSeq) {
        if (st.blinkSeq == 0) return@LaunchedEffect
        runCatching {
            val tb = java.awt.Taskbar.getTaskbar()
            if (tb.isSupported(java.awt.Taskbar.Feature.USER_ATTENTION_WINDOW)) tb.requestWindowUserAttention(window)
        }
    }
}

private fun badgeImage(n: Int, red: Boolean): java.awt.image.BufferedImage {
    val sz = 32
    val img = java.awt.image.BufferedImage(sz, sz, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.color = if (red) java.awt.Color(0xE7, 0x4C, 0x3C) else java.awt.Color(0xF3, 0x9C, 0x12)
    g.fillOval(0, 0, sz, sz)
    g.color = java.awt.Color.WHITE
    val t = if (n > 9) "9+" else n.toString()
    g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, if (t.length > 1) 17 else 21)
    val fm = g.fontMetrics
    g.drawString(t, (sz - fm.stringWidth(t)) / 2, (sz - fm.height) / 2 + fm.ascent)
    g.dispose()
    return img
}
