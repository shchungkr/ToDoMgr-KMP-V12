package com.done.app.util

import java.time.LocalDate
import java.time.ZoneId

/**
 * 일정 시간대 선택 목록: 주요 도시(GMT 순) + 그 외는 도시 없이 GMT 오프셋만.
 * 도시는 서머타임이 자동 반영되고, GMT 항목은 고정 오프셋.
 */
object EventZones {
    /** 주요 도시 (표시 순서는 options()에서 GMT 순으로 정렬) */
    val cities: List<Pair<String, String>> = listOf(
        "America/Los_Angeles" to "LA",
        "America/New_York" to "뉴욕",
        "Europe/London" to "런던",
        "Europe/Paris" to "파리",
        "Asia/Kolkata" to "델리",
        "Asia/Bangkok" to "방콕",
        "Asia/Shanghai" to "북경",
        "Asia/Seoul" to "서울",
        "Australia/Sydney" to "시드니"
    )

    /** 도시 없이 고르는 GMT 고정 오프셋 (GMT-12 ~ GMT+14). IANA 의 Etc/GMT 는 부호가 반대 */
    private fun gmtId(h: Int) = when {
        h == 0 -> "Etc/GMT"
        h > 0 -> "Etc/GMT-$h"
        else -> "Etc/GMT+${-h}"
    }
    /** 1시간 단위로 떨어지지 않는 고정 오프셋 (도시 없이 GMT 로만). ZoneOffset id 형식 "+05:30" */
    private val fractionalOffsets = listOf("-09:30", "-03:30", "-02:30", "+03:30", "+04:30", "+05:30",
        "+05:45", "+06:30", "+08:45", "+09:30", "+10:30", "+12:45", "+13:45")
    /** GMT 목록: 1시간 단위(GMT-12 ~ GMT+14) + 30·45분 단위, 오프셋 순 */
    val gmtIds: List<String> = ((-12..14).map { gmtId(it) } + fractionalOffsets)
        .sortedBy { runCatching { ZoneId.of(it).rules.getOffset(java.time.Instant.EPOCH).totalSeconds }.getOrDefault(0) }

    private fun offsetSec(id: String, date: LocalDate): Int =
        runCatching { ZoneId.of(id).rules.getOffset(date.atTime(12, 0)).totalSeconds }.getOrDefault(0)

    /** 선택 목록: [현재 위치(목록에 없을 때)] + 주요 도시(GMT 순) + GMT 오프셋 */
    fun options(date: String? = null): List<String> {
        val d = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val cityIds = cities.sortedBy { offsetSec(it.first, d) }.map { it.first }
        val dev = ZoneId.systemDefault().id
        val head = if (dev in cityIds || dev in gmtIds) emptyList() else listOf(dev)
        return head + cityIds + gmtIds
    }

    fun isGmt(id: String) = id.startsWith("Etc/GMT") || id == "GMT" || id == "UTC" ||
        id.startsWith("+") || id.startsWith("-")

    /** 고정 오프셋 id("+05:30")면 ZoneOffset — 구글 캘린더에는 시간대 이름 대신 시각에 오프셋을 붙여 보냄 */
    fun fixedOffset(id: String): java.time.ZoneOffset? =
        if (id.startsWith("+") || id.startsWith("-")) runCatching { java.time.ZoneOffset.of(id) }.getOrNull() else null

    fun name(id: String): String = cities.firstOrNull { it.first == id }?.second
        ?: (if (id == "Asia/Beijing") "북경" else id.substringAfterLast('/').replace('_', ' '))

    private fun gmtText(id: String, d: LocalDate): String {
        val total = offsetSec(id, d)
        val sign = if (total >= 0) "+" else "-"
        val h = kotlin.math.abs(total) / 3600; val m = (kotlin.math.abs(total) % 3600) / 60
        return "GMT$sign$h" + (if (m != 0) ":%02d".format(m) else "")
    }

    /** 예: "시드니 (GMT+11)", GMT 항목은 "GMT+9" — date 기준 오프셋 */
    fun label(id: String, date: String? = null): String {
        val d = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val gmt = gmtText(id, d)
        return if (isGmt(id)) gmt else "${name(id)} ($gmt)"
    }

    /** 메모용 짧은 이름: 도시는 "시드니", GMT 항목은 "GMT+9" */
    fun shortName(id: String, date: String? = null): String {
        val d = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        return if (isGmt(id)) gmtText(id, d) else name(id)
    }

    /** 메모 자동 줄 — 예: "(서울 10:00, 시드니 12:00)". 날짜가 다르면 "(서울 11/30 22:00, 시드니 12/1 00:00)".
     *  시간 미지정이거나 한국 시간대면 null */
    fun memoLine(startDate: String?, startTime: String?, zoneId: String?): String? {
        val z = zoneId?.takeIf { it.isNotBlank() } ?: return null
        if (z == "Asia/Seoul") return null
        val t = startTime?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val local = LocalDate.parse(startDate).atTime(java.time.LocalTime.parse(t)).atZone(ZoneId.of(z))
            val seoul = local.withZoneSameInstant(ZoneId.of("Asia/Seoul"))
            val diffDay = local.toLocalDate() != seoul.toLocalDate()
            fun f(x: java.time.ZonedDateTime) = (if (diffDay) "${x.monthValue}/${x.dayOfMonth} " else "") +
                "%02d:%02d".format(x.hour, x.minute)
            "(서울 ${f(seoul)}, ${shortName(z, startDate)} ${f(local)})"
        }.getOrNull()
    }

    private val autoLineRe = Regex("""^\(서울 [^()]*\)$""")

    /** 메모에서 이전 자동 줄을 지우고 새 줄(있으면)을 맨 끝에 붙임 */
    fun applyMemo(note: String, line: String?): String {
        val kept = note.lines().filterNot { autoLineRe.matches(it.trim()) }.joinToString("\n").trimEnd()
        return when {
            line == null -> kept
            kept.isEmpty() -> line
            else -> "$kept\n$line"
        }
    }
}
