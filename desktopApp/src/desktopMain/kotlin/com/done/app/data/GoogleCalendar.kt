package com.done.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 앱 전체에서 공유하는 구글 캘린더 서비스 인스턴스 */
object GoogleCalendar {
    val service: GoogleCalendarService by lazy { GoogleCalendarService() }

    /** 패널이 닫혀도 끝까지 실행되는 앱 범위 코루틴 (캘린더 반영용) */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
