package com.done.app.data

/** 앱 전체에서 공유하는 구글 캘린더 서비스 인스턴스 */
object GoogleCalendar {
    val service: GoogleCalendarService by lazy { GoogleCalendarService() }
}
