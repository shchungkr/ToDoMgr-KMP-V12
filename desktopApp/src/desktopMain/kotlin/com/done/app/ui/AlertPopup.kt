package com.done.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.done.app.data.DesktopNotifier
import com.done.app.data.DesktopNotifySettings
import com.done.app.data.TrayItem
import kotlinx.coroutines.delay

/**
 * 알림 창 — 화면 구석에 뜨는 작은 카드 (Windows: 오른쪽 아래 작업표시줄 위 / macOS: 오른쪽 위 메뉴바 아래).
 * 트레이 아이콘이 숨겨져 있어도 보이도록 앱이 직접 띄움 (OS 알림·스크립트 사용 안 함).
 *  - 마감·지연 알림 시점이 되거나, 앱을 켰을 때 지연 항목이 있으면 뜸
 *  - 항목마다 [완료] [30분 후] [열기], 최대 3건 + "외 N건"
 *  - 마감만 있으면 10초 뒤 자동으로 닫힘(마우스를 올려 두면 유지), 지연이 있으면 ✕ 를 누를 때까지 유지
 *  - 포커스를 빼앗지 않음 (입력 중이던 다른 앱을 방해하지 않음)
 */
@Composable
fun AlertPopupHost(
    notifier: DesktopNotifier,
    onOpen: () -> Unit,
    onComplete: (TrayItem) -> Unit
) {
    val st by notifier.status.collectAsState()
    var shown by remember { mutableStateOf<List<TrayItem>>(emptyList()) }
    var daily by remember { mutableStateOf<Int?>(null) }
    var visible by remember { mutableStateOf(false) }
    var lastSeq by remember { mutableStateOf(0) }

    fun close() { visible = false; shown = emptyList(); daily = null }

    // 새 알림 → 창에 추가 (이미 떠 있으면 합침)
    LaunchedEffect(st.blinkSeq) {
        if (st.blinkSeq == 0 || st.blinkSeq == lastSeq) return@LaunchedEffect
        lastSeq = st.blinkSeq
        if (!DesktopNotifySettings.popupEnabled) return@LaunchedEffect
        if (st.alerts.isEmpty() && st.dailyAlert == null) return@LaunchedEffect
        shown = st.alerts + shown.filter { s -> st.alerts.none { it.key == s.key } }
        if (st.dailyAlert != null) daily = st.dailyAlert
        visible = true
    }
    // 앱이나 트레이에서 완료·미루기 한 항목은 창에서도 빼기
    LaunchedEffect(st.items) {
        if (!visible) return@LaunchedEffect
        shown = shown.filter { s -> st.items.any { it.key == s.key } }
        if (shown.isEmpty() && daily == null) close()
    }
    if (!visible) return

    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val sticky = shown.any { it.overdue }
    // 자동 닫힘: 지연 없음 + 마우스가 안 올라가 있을 때 10초
    LaunchedEffect(visible, hovered, sticky, shown.size, daily) {
        if (sticky || hovered) return@LaunchedEffect
        delay(10_000)
        close()
    }

    val rows = shown.take(3)
    val more = shown.size - rows.size
    val wDp = 340
    val hDp = 44 + rows.size * 68 + (if (more > 0) 24 else 0) + (if (daily != null) 44 else 0) + 10
    val isMac = remember { System.getProperty("os.name").contains("Mac", ignoreCase = true) }
    // 작업표시줄·메뉴바를 뺀 화면 영역 (배율 적용 좌표 = dp)
    val area = remember(hDp) { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
    val x = area.x + area.width - wDp - 12
    val y = if (isMac) area.y + 10 else area.y + area.height - hDp - 12
    val state = rememberWindowState(position = WindowPosition(x.dp, y.dp), size = DpSize(wDp.dp, hDp.dp))
    LaunchedEffect(hDp) {
        state.size = DpSize(wDp.dp, hDp.dp)
        state.position = WindowPosition(x.dp, y.dp)
    }

    Window(
        onCloseRequest = { close() },
        state = state,
        title = "To Do Manager 알림",
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = false
    ) {
        Box(Modifier.fillMaxSize().padding(4.dp)) {
            Column(
                Modifier.fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.surface)
                    .border(1.dp, if (sticky) AppColors.danger.copy(alpha = 0.6f) else AppColors.border, RoundedCornerShape(12.dp))
                    .hoverable(hover)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                // 머리: 앱 이름 + 닫기
                Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (sticky) "⚠ To Do Manager" else "⏰ To Do Manager",
                        style = AppType.caption.copy(fontWeight = FontWeight.SemiBold,
                            color = if (sticky) AppColors.danger else AppColors.textSecondary),
                        modifier = Modifier.weight(1f).clickable { onOpen(); close() })
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).clickable { close() },
                        contentAlignment = Alignment.Center) {
                        Text("✕", style = AppType.caption.copy(color = AppColors.textHint, fontSize = 13.sp))
                    }
                }
                val hm = java.time.format.DateTimeFormatter.ofPattern("M.d(E) a h:mm", java.util.Locale.KOREAN)
                rows.forEach { it ->
                    Column(Modifier.fillMaxWidth().height(68.dp), verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it.title, style = AppType.body.copy(fontWeight = FontWeight.Medium,
                                color = if (it.overdue) AppColors.overdueText else AppColors.textPrimary),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text((if (it.overdue) "지연 · " else "마감 ") + it.due.format(hm),
                                style = AppType.caption.copy(color = if (it.overdue) AppColors.overdueText else AppColors.dueText))
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PopBtn("완료", AppColors.primary, Color.White) {
                                onComplete(it); shown = shown.filterNot { s -> s.key == it.key }
                                if (shown.isEmpty() && daily == null) close()
                            }
                            PopBtn("30분 후", AppColors.surfaceElevated, AppColors.textPrimary) {
                                notifier.snooze(it.key); shown = shown.filterNot { s -> s.key == it.key }
                                if (shown.isEmpty() && daily == null) close()
                            }
                            PopBtn("열기", AppColors.surfaceElevated, AppColors.textPrimary) { onOpen(); close() }
                            Spacer(Modifier.weight(1f))
                            Text(it.kind, style = AppType.caption.copy(color = AppColors.textHint),
                                modifier = Modifier.align(Alignment.CenterVertically))
                        }
                    }
                }
                if (more > 0) Text("…외 ${more}건", style = AppType.caption,
                    modifier = Modifier.height(24.dp).clickable { onOpen(); close() })
                daily?.let { n ->
                    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("오늘 남은 일 ${n}건", style = AppType.body, modifier = Modifier.weight(1f))
                        PopBtn("열기", AppColors.primary, Color.White) { onOpen(); close() }
                    }
                }
            }
        }
    }
}

@Composable
private fun PopBtn(text: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(Modifier.height(26.dp).clip(RoundedCornerShape(6.dp)).background(bg).clickable(onClick = onClick)
        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Text(text, style = AppType.caption.copy(color = fg, fontWeight = FontWeight.Medium))
    }
}
