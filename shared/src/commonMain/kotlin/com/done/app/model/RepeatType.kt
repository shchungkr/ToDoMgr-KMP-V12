package com.done.app.model

enum class RepeatType {
    NONE, DAILY, WEEKLY, WEEKDAYS, MONTHLY;
    fun displayName() = when(this) {
        NONE->"없음"; DAILY->"매일"; WEEKLY->"매주"; WEEKDAYS->"요일 반복"; MONTHLY->"매월"
    }
}
