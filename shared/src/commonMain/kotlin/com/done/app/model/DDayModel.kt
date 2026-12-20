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
    val googleEventId: String? = null,
    val timeZone: String? = null         // 일정 시간대 (IANA). null = 한국
) {
    companion object { const val HOME_ZONE = "Asia/Seoul" }

    /** 일정 시간대 (IANA, 예: Australia/Sydney). 비어 있으면 한국 (이 기능 이전에 만든 일정) */
    val zoneId: String get() = timeZone?.takeIf { it.isNotBlank() } ?: HOME_ZONE
    /** 시간 지정 일정이면서 한국 시간대가 아님 → 목록에 (현지) 표시 */
    val isForeignZone: Boolean get() = isEvent && !startTime.isNullOrBlank() && zoneId != HOME_ZONE
    /** (현지) 일정이면서 지금 기기 시간대와 시차가 있음 → 오늘 메뉴에서 "현지 일정" 섹션으로 따로 모음 */
    val isAwayZone: Boolean get() = isForeignZone && runCatching {
        val now = java.time.Instant.now()
        java.time.ZoneId.of(zoneId).rules.getOffset(now) != java.time.ZoneId.systemDefault().rules.getOffset(now)
    }.getOrDefault(true)
    /** 기기 현재 시각(now)을 일정 시간대의 시각으로 변환 */
    private fun inEventZone(now: java.time.LocalDateTime): java.time.LocalDateTime = runCatching {
        now.atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(java.time.ZoneId.of(zoneId)).toLocalDateTime()
    }.getOrDefault(now)

    /** 일정: 시작일 (없으면 dday) */
    val eventStart: String get() = startDate?.takeIf { it.isNotBlank() } ?: dday

    /** 일정 시간대의 (날짜, 시각)을 기기 현재 시간대로 변환. 종일이거나 변환 실패 시 그대로 */
    private fun toDevice(date: String, time: String?): Pair<String, String?> {
        val t = time?.takeIf { it.isNotBlank() } ?: return date to time
        // (현지) 일정은 변환하지 않고 항상 현지 시각 그대로 표시
        if (isForeignZone) return date to t
        return runCatching {
            val dz = java.time.ZoneId.systemDefault()
            val ez = java.time.ZoneId.of(zoneId)
            if (dz.id == ez.id) return date to t
            val ldt = java.time.LocalDate.parse(date).atTime(java.time.LocalTime.parse(t))
            val conv = ldt.atZone(ez).withZoneSameInstant(dz).toLocalDateTime()
            conv.toLocalDate().toString() to "%02d:%02d".format(conv.hour, conv.minute)
        }.getOrDefault(date to t)
    }
    /** 표시용 시작일(한국 일정은 기기 시간대로 변환, (현지) 일정은 현지 그대로)/시작시각/종료일/종료시각 — 편집·동기화는 원래 값 사용 */
    val dispStart: String get() = toDevice(eventStart, startTime).first
    val dispStartTime: String? get() = toDevice(eventStart, startTime).second
    val dispEnd: String get() = toDevice(dday, endTime?.takeIf { it.isNotBlank() } ?: startTime).first
    val dispEndTime: String? get() = endTime?.takeIf { it.isNotBlank() }?.let { toDevice(dday, it).second }

    /** 일정 진행 상태: 0=시작 전, 1=진행 중(시작됨), 2=종료. 시간 미지정(종일)은 종료일 24시에 종료 */
    fun eventState(nowDevice: java.time.LocalDateTime = java.time.LocalDateTime.now()): Int = runCatching {
        val now = inEventZone(nowDevice)
        val sd = java.time.LocalDate.parse(eventStart); val ed = java.time.LocalDate.parse(dday)
        fun t(s: String) = java.time.LocalTime.parse(s)
        val st = startTime?.takeIf { it.isNotBlank() }
        val start = if (st == null) sd.atStartOfDay() else sd.atTime(t(st))
        val end = if (st == null) ed.plusDays(1).atStartOfDay()
            else ed.atTime(endTime?.takeIf { it.isNotBlank() }?.let { t(it) } ?: t(st).plusHours(1))
        when { !now.isBefore(end) -> 2; !now.isBefore(start) -> 1; else -> 0 }
    }.getOrDefault(if (dday < java.time.LocalDate.now().toString()) 2 else 0)

    /** 일정 진행률 0.0~1.0 (시작 전 0, 종료 후 1) — 목록 체크박스를 시계처럼 채우는 데 사용 */
    fun eventProgress(nowDevice: java.time.LocalDateTime = java.time.LocalDateTime.now()): Float = runCatching {
        val now = inEventZone(nowDevice)
        val sd = java.time.LocalDate.parse(eventStart); val ed = java.time.LocalDate.parse(dday)
        fun t(s: String) = java.time.LocalTime.parse(s)
        val st = startTime?.takeIf { it.isNotBlank() }
        val start = if (st == null) sd.atStartOfDay() else sd.atTime(t(st))
        val end = if (st == null) ed.plusDays(1).atStartOfDay()
            else ed.atTime(endTime?.takeIf { it.isNotBlank() }?.let { t(it) } ?: t(st).plusHours(1))
        val total = java.time.Duration.between(start, end).toMillis().coerceAtLeast(1L)
        val done = java.time.Duration.between(start, now).toMillis()
        (done.toFloat() / total).coerceIn(0f, 1f)
    }.getOrDefault(if (eventState(nowDevice) == 2) 1f else 0f)

    /** 일정 날짜/시간 표시 — 예) "11.8(일) 14:00 ~ 15:00", "11.8(일) ~ 11.10(화) 종일" */
    fun eventWhenText(): String {
        fun lbl(d: String) = runCatching {
            val ld = java.time.LocalDate.parse(d)
            "${ld.monthValue}.${ld.dayOfMonth}(${"월화수목금토일"[ld.dayOfWeek.value - 1]})"
        }.getOrDefault(d)
        // 데스크탑은 할일과 같은 12시간제 ("오전10:00")
        fun t12(t: String): String {
            val h = t.substringBefore(":").toIntOrNull() ?: return t
            val m = t.substringAfter(":", "00")
            val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
            return "${if (h < 12) "오전" else "오후"}$h12:$m"
        }
        val s = lbl(dispStart); val same = dispEnd == dispStart
        val st = dispStartTime?.takeIf { it.isNotBlank() }
        return if (st == null) {
            if (same) "$s 종일" else "$s ~ ${lbl(dispEnd)} 종일"
        } else {
            val et = dispEndTime?.takeIf { it.isNotBlank() }
            if (same) "$s ${t12(st)}" + (if (et != null) " ~ ${t12(et)}" else "")
            else "$s ${t12(st)} ~ ${lbl(dispEnd)}" + (if (et != null) " ${t12(et)}" else "")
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
