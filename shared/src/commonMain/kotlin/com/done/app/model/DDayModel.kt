package com.done.app.model

data class DDayModel(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val note: String = "",
    val dday: String,           // yyyy-MM-dd
    val category: String? = null,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val isLocked: Boolean = false,
    // ── 일정(이벤트) 전용: isEvent=true 면 dday 는 "마지막 날"(종료일, 없으면 시작일), startDate 는 시작일
    val isEvent: Boolean = false,
    val startDate: String? = null,       // yyyy-MM-dd (일정 시작일)
    val startTime: String? = null,       // HH:mm (null 이면 종일)
    val endTime: String? = null,         // HH:mm
    val googleEventId: String? = null
) {
    /** 일정: 시작일 (없으면 dday) */
    val eventStart: String get() = startDate?.takeIf { it.isNotBlank() } ?: dday

    /** 일정 날짜/시간 표시 — 예) "11.8(일) 14:00 ~ 15:00", "11.8(일) ~ 11.10(화) 종일" */
    fun eventWhenText(): String {
        fun lbl(d: String) = runCatching {
            val ld = java.time.LocalDate.parse(d)
            "${ld.monthValue}.${ld.dayOfMonth}(${"월화수목금토일"[ld.dayOfWeek.value - 1]})"
        }.getOrDefault(d)
        val s = lbl(eventStart); val same = dday == eventStart
        return if (startTime.isNullOrBlank()) {
            if (same) "$s 종일" else "$s ~ ${lbl(dday)} 종일"
        } else {
            val et = endTime?.takeIf { it.isNotBlank() }
            if (same) "$s $startTime" + (if (et != null) " ~ $et" else "")
            else "$s $startTime ~ ${lbl(dday)}" + (if (et != null) " $et" else "")
        }
    }

    /** D-N 라벨 계산 */
    fun dDayLabel(): String = try {
        val fmt  = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val diff = java.time.LocalDate.now().until(
            java.time.LocalDate.parse(dday, fmt), java.time.temporal.ChronoUnit.DAYS)
        when {
            diff > 0L  -> "D-$diff"
            diff == 0L -> "D-0"
            else       -> "D+${-diff}"
        }
    } catch (e: Exception) { dday }

    fun isPastDue(): Boolean = try {
        val today = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        dday < today
    } catch (e: Exception) { false }

    /** 완료 정렬용 가상 완료시각: D-Day 해당 날짜의 23:59:59 (지난 경우에만 의미 있음) */
    fun pseudoCompletedAt(): Long = try {
        java.time.LocalDate.parse(dday, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            .atTime(23, 59, 59)
            .atZone(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()
    } catch (e: Exception) { 0L }
}
