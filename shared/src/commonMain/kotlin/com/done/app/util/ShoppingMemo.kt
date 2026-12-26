package com.done.app.util

/**
 * 쇼핑목록 체크리스트의 하위항목 메모: "주문 10.1·배송 10.3·쿠팡" 형식.
 * 주문일/배송일/구매처는 각각 생략 가능. 날짜는 월.일 (연도 없음, 0 채움 없음).
 */
object ShoppingMemo {
    const val TEMPLATE_NAME = "쇼핑목록"
    val VENDORS = listOf("쿠팡", "네이버", "아마존", "직접입력")

    /** 쇼핑목록 체크리스트인지 (이름이 "쇼핑목록" 또는 "쇼핑목록(카테고리)") */
    fun isShoppingTitle(title: String?): Boolean =
        title != null && (title == TEMPLATE_NAME || title.startsWith("$TEMPLATE_NAME("))

    /** 카테고리를 붙인 체크리스트 이름: 쇼핑목록(카테고리) */
    fun titleFor(category: String?): String =
        if (category.isNullOrBlank()) TEMPLATE_NAME else "$TEMPLATE_NAME($category)"

    data class Parsed(
        val orderMonth: Int? = null, val orderDay: Int? = null,
        val deliveryMonth: Int? = null, val deliveryDay: Int? = null,
        val vendor: String = ""
    )

    private val datePart = Regex("""^(주문|배송) (\d{1,2})\.(\d{1,2})$""")

    fun parse(memo: String?): Parsed {
        if (memo.isNullOrBlank()) return Parsed()
        var p = Parsed()
        memo.split("·").map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
            val m = datePart.find(part)
            p = when {
                m != null && m.groupValues[1] == "주문" ->
                    p.copy(orderMonth = m.groupValues[2].toInt(), orderDay = m.groupValues[3].toInt())
                m != null ->
                    p.copy(deliveryMonth = m.groupValues[2].toInt(), deliveryDay = m.groupValues[3].toInt())
                else -> p.copy(vendor = part)
            }
        }
        return p
    }

    private fun valid(m: Int?, d: Int?) = m != null && d != null && m in 1..12 && d in 1..31

    fun format(p: Parsed): String {
        val parts = mutableListOf<String>()
        if (valid(p.orderMonth, p.orderDay)) parts += "주문 ${p.orderMonth}.${p.orderDay}"
        if (valid(p.deliveryMonth, p.deliveryDay)) parts += "배송 ${p.deliveryMonth}.${p.deliveryDay}"
        if (p.vendor.isNotBlank()) parts += p.vendor.trim()
        return parts.joinToString("·")
    }
}
