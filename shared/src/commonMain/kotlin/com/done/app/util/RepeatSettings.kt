package com.done.app.util

interface RepeatSettingsStore {
    fun getDailyCount(): Int
    fun getWeeklyCount(): Int
    fun getMonthlyCount(): Int
    fun getWeeklyDay(): String      // "MONDAY"~"SUNDAY" or ""
    fun getMonthlyDay(): String     // "1" or "LAST" or ""

    fun setDailyCount(v: Int)
    fun setWeeklyCount(v: Int)
    fun setMonthlyCount(v: Int)
    fun setWeeklyDay(v: String)
    fun setMonthlyDay(v: String)

    // 기본보기 범위: "month" = 한달내, "all" = 전체
    fun getViewRange(): String
    fun setViewRange(v: String)

    // 완료숨김 저장 (기본 구현: 미지원)
    fun getHideCompleted(): Boolean = false
    fun setHideCompleted(v: Boolean) {}
    // 하위 호환
    fun getHideCompletedToday(): Boolean = getHideCompleted()
    fun setHideCompletedToday(v: Boolean) = setHideCompleted(v)
    fun getHideCompletedGlobal(): Boolean = getHideCompleted()
    fun setHideCompletedGlobal(v: Boolean) = setHideCompleted(v)
}
