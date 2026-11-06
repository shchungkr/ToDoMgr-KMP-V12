package com.done.app.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch

/**
 * 앱을 켤 때 구글 캘린더 연결이 만료돼 있으면 "다시 연결" 창을 띄운다.
 * (테스트 상태의 구글 앱은 7일마다 승인이 만료됨)
 */
@Composable
fun GoogleReconnectPrompt() {
    val gcal = remember { com.done.app.data.GoogleCalendar.service }
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    // 앱 시작 시 + 켜 둔 동안 1시간마다 연결 만료 여부 확인
    LaunchedEffect(Unit) {
        while (true) {
            if (!show && gcal.isConnected && gcal.isExpired()) show = true
            kotlinx.coroutines.delay(60L * 60L * 1000L)
        }
    }
    // 사용 중(일정 등록·수정 등) 토큰이 거부된 경우에도 안내창 표시
    val expiredNow by gcal.expired.collectAsState()
    LaunchedEffect(expiredNow) { if (expiredNow) show = true }
    if (!show) return

    AlertDialog(
        onDismissRequest = { if (!busy) { show = false; gcal.dismissExpired() } },
        title = { Text("구글 캘린더 연결이 만료됐어요", style = AppType.title) },
        text = {
            Text(
                if (message.isNotEmpty()) message
                else if (busy) "브라우저에서 구글 로그인을 완료해주세요…"
                else "다시 연결하면 캘린더 일정을 계속 등록·수정할 수 있어요. 브라우저가 열리면 계정을 선택하고 허용을 눌러주세요.",
                style = AppType.body)
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true; message = ""
                scope.launch {
                    val err = gcal.connect()
                    busy = false
                    if (err == null) { show = false; gcal.dismissExpired() } else message = err
                }
            }) { Text(if (busy) "연결 중…" else "다시 연결") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { show = false; gcal.dismissExpired() }) { Text("나중에") } }
    )
}
