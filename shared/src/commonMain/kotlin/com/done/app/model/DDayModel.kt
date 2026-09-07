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
    val isLocked: Boolean = false
) {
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
