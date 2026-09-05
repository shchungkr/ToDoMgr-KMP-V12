package com.done.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import com.done.app.data.DesktopDropboxService
import com.dropbox.core.DbxPKCEWebAuth
import com.dropbox.core.DbxRequestConfig
import com.dropbox.core.DbxWebAuth
import com.dropbox.core.TokenAccessType
import com.dropbox.core.oauth.DbxCredential
import kotlinx.coroutines.*
import java.awt.Desktop
import java.net.URI

@Composable
fun DropboxAuthDialog(
    dropbox: DesktopDropboxService,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    var step by remember { mutableStateOf(0) }
    var authCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }
    var pkceAuth by remember { mutableStateOf<DbxPKCEWebAuth?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dropbox 연결") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (step) {
                    0 -> {
                        Text("Dropbox 계정을 연결하면 Android 앱과 데이터를 동기화할 수 있어요.",
                            fontSize = 13.sp, color = Color(0xFF555577))
                        Text("'연결 시작'을 누르면 브라우저가 열려요.",
                            fontSize = 12.sp, color = Color(0xFFAAAAAA))
                    }
                    1 -> {
                        Text("브라우저에서 Dropbox 로그인 후 표시되는 인증 코드를 입력해주세요.",
                            fontSize = 13.sp)
                        OutlinedTextField(
                            value = authCode,
                            onValueChange = { authCode = it.trim() },
                            label = { Text("인증 코드") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        if (errorMsg.isNotEmpty())
                            Text(errorMsg, fontSize = 11.sp, color = Color(0xFFC62828))
                    }
                    2 -> Text("Dropbox 연결 완료!", fontSize = 14.sp, color = Color(0xFF2E7D32))
                    3 -> Text("연결 실패: $errorMsg", fontSize = 13.sp, color = Color(0xFFC62828))
                }
            }
        },
        confirmButton = {
            when (step) {
                0 -> Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        try {
                            val config = DbxRequestConfig
                                .newBuilder("DONE-TaskManager/1.0-Desktop").build()
                            val auth = DbxPKCEWebAuth(
                                config,
                                com.dropbox.core.DbxAppInfo(DesktopDropboxService.APP_KEY)
                            )
                            val req = DbxWebAuth.Request.newBuilder()
                                .withTokenAccessType(TokenAccessType.OFFLINE)
                                .withNoRedirect()
                                .build()
                            val url = auth.authorize(req)
                            withContext(Dispatchers.Main) { pkceAuth = auth }
                            if (Desktop.isDesktopSupported())
                                Desktop.getDesktop().browse(URI(url))
                            withContext(Dispatchers.Main) { step = 1 }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                errorMsg = e.message ?: "오류"
                                step = 3
                            }
                        }
                    }
                }) { Text("연결 시작") }

                1 -> Button(
                    onClick = {
                        if (authCode.isBlank()) {
                            errorMsg = "코드를 입력해주세요"
                            return@Button
                        }
                        scope.launch(Dispatchers.IO) {
                            try {
                                // finishFromCode -> DbxAuthFinish
                                val finish = pkceAuth!!.finishFromCode(authCode)
                                // DbxAuthFinish -> DbxCredential 변환
                                val credential = DbxCredential(
                                    finish.accessToken,
                                    finish.expiresAt,
                                    finish.refreshToken,
                                    DesktopDropboxService.APP_KEY
                                )
                                val serialized =
                                    DbxCredential.Writer.writeToString(credential)
                                withContext(Dispatchers.Main) {
                                    dropbox.saveToken(serialized)
                                    step = 2
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    errorMsg = "코드가 올바르지 않아요: ${e.message}"
                                }
                            }
                        }
                    },
                    enabled = authCode.isNotBlank()
                ) { Text("확인") }

                2 -> Button(onClick = { onSuccess(); onDismiss() }) { Text("완료") }
                3 -> Button(onClick = { step = 0; errorMsg = "" }) { Text("다시 시도") }
            }
        },
        dismissButton = {
            if (step != 2) TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}
