package com.done.app.util

import com.done.app.model.RepeatType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

object DateUtil {
    private val dateFmt  = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val shortFmt = DateTimeFormatter.ofPattern("yy.MM.dd")

    fun today(): String = LocalDate.now().format(dateFmt)

    fun toLocalDate(s: String?): LocalDate? =
        s?.let { runCatching { LocalDate.parse(it, dateFmt) }.getOrNull() }

    fun formatDate(d: LocalDate): String = d.format(dateFmt)

    fun formatDisplay(dateStr: String?, timeStr: String? = null): String {
        if (dateStr.isNullOrBlank()) return ""
        val d = toLocalDate(dateStr) ?: return dateStr
        val today = LocalDate.now()
        val diff = java.time.temporal.ChronoUnit.DAYS.between(today, d).toInt()
        val base = when {
            d < today  -> "지남"
            d == today -> "오늘"
            diff == 1  -> "내일"
            diff in 2..6 -> {
                val KO_DOW = arrayOf("월요일","화요일","수요일","목요일","금요일","토요일","일요일")
                KO_DOW[d.dayOfWeek.value - 1]  // MONDAY=1 ~ SUNDAY=7
            }
            else -> "${d.monthValue}/${d.dayOfMonth}"
        }
        return if (!timeStr.isNullOrBlank()) {
            val parts = timeStr.split(":")
            val h = parts[0].toIntOrNull() ?: 0
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val ampm = if (h < 12) "오전" else "오후"
            val h12 = if (h == 0) 12 else if (h > 12) h - 12 else h
            "$base $ampm$h12:${m.toString().padStart(2, '0')}"
        } else base
    }

    fun isOverdue(dateStr: String?, timeStr: String? = null): Boolean {
        if (dateStr.isNullOrBlank()) return false
        val d = toLocalDate(dateStr) ?: return false
        return if (!timeStr.isNullOrBlank()) {
            val parts = timeStr.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: 0
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            LocalDateTime.of(d, LocalTime.of(h, m)).isBefore(LocalDateTime.now())
        } else d.isBefore(LocalDate.now())
    }

    /** 한글 요일 한 글자 (월~일). 런타임에 로케일 데이터가 없어도 항상 한국어로 나오도록 직접 매핑 */
    fun koDow(d: LocalDate): String = "월화수목금토일"[d.dayOfWeek.value - 1].toString()


    fun isToday(s: String?) = s != null && s == today()

    /**
     * 반복 할일 첫 번째 마감일 (안드로이드와 동일)
     * - DAILY: 오늘
     * - WEEKLY: weeklyDay 지정 시 오늘 이후 해당 요일
     * - MONTHLY: "1"→이번/다음달 1일, "LAST"→이번/다음달 말일
     */
    fun firstRepeatDate(type: RepeatType, weeklyDay: String, monthlyDay: String): String {
        val today = LocalDate.now()
        return when (type) {
            RepeatType.DAILY -> formatDate(today)
            RepeatType.WEEKLY -> {
                if (weeklyDay.isNotBlank()) {
                    val dow = runCatching { DayOfWeek.valueOf(weeklyDay) }.getOrNull()
                    if (dow != null) {
                        val next = if (today.dayOfWeek == dow) today
                                   else today.with(TemporalAdjusters.next(dow))
                        formatDate(next)
                    } else formatDate(today.plusWeeks(1))
                } else formatDate(today.plusWeeks(1))
            }
            RepeatType.MONTHLY -> when (monthlyDay) {
                "1" -> {
                    val d = if (today.dayOfMonth == 1) today
                            else today.plusMonths(1).withDayOfMonth(1)
                    formatDate(d)
                }
                "LAST" -> {
                    val lastThisMonth = today.with(TemporalAdjusters.lastDayOfMonth())
                    val d = if (today == lastThisMonth) today
                            else if (today < lastThisMonth) lastThisMonth
                            else today.plusMonths(1).with(TemporalAdjusters.lastDayOfMonth())
                    formatDate(d)
                }
                else -> formatDate(today.plusMonths(1))
            }
            else -> formatDate(today)
        }
    }

    /** 반복 다음 마감일 (이전 날짜 기준) */
    fun nextRepeatDate(cur: String?, type: RepeatType,
                       days: List<DayOfWeek> = emptyList(),
                       weeklyDay: String = "", monthlyDay: String = ""): String {
        val base = cur?.let { toLocalDate(it) } ?: LocalDate.now()
        val next = when (type) {
            RepeatType.DAILY   -> base.plusDays(1)
            RepeatType.WEEKLY  -> base.plusWeeks(1)
            RepeatType.MONTHLY -> when (monthlyDay) {
                "1"    -> base.plusMonths(1).withDayOfMonth(1)
                "LAST" -> base.plusMonths(1).with(TemporalAdjusters.lastDayOfMonth())
                else   -> base.plusMonths(1)
            }
            RepeatType.WEEKDAYS -> {
                var c = base.plusDays(1)
                repeat(7) { if (c.dayOfWeek !in days) c = c.plusDays(1) }
                c
            }
            else -> base
        }
        return formatDate(next)
    }
}
