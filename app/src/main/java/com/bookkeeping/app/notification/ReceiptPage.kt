package com.bookkeeping.app.notification

import com.bookkeeping.app.notification.ocr.OcrTextParser

/** 查看历史交易页面时只核对原记录，不因打开账单再入账。 */
internal object ReceiptPage {
    private val header = Regex("""账单详情|交易详情|支付凭证|付款凭证|支付详情""")
    private val total = Regex("""(?m)^(?:[ \t]*(?:付款金额|支付金额|交易金额|实付金额|支出金额|金额)[：:\s]*)?[ \t]*([−-]?)\s*[¥￥]?[ \t]*(\d{1,9}\.\d{2})[ \t]*元?\s*$""")
    private val negative = Regex("""交易失败|支付失败|已退款|已退还|已取消|已关闭|退款成功|转账|收款成功|已收款|已到账|已入账|收入金额|待支付|待付款|支付密码|验证码""")

    fun isDetail(text: String) = header.containsMatchIn(text.take(350)) &&
        ("支付时间" in text || "交易时间" in text || "付款时间" in text)

    fun parse(pkg: String, text: String): Receipt? {
        val source = when (pkg) {
            OcrTextParser.PKG_WECHAT -> "WECHAT"
            OcrTextParser.PKG_ALIPAY -> "ALIPAY"
            else -> return null
        }
        if (!isDetail(text) || negative.containsMatchIn(text)) return null
        val time = OcrTextParser.extractTxTimes(text).distinct().singleOrNull() ?: return null
        val message = text.withoutAmountGrouping()
        val amounts = total.findAll(message).toList()
        if (amounts.none { it.groupValues[1].isNotEmpty() } &&
            listOf("支付成功", "付款成功", "已支付", "支付凭证", "付款凭证").none { it in text }) return null
        val cents = amounts.map { it.groupValues[2].toBigDecimal().movePointRight(2).longValueExact() }
            .distinct().singleOrNull()?.takeIf { it > 0 } ?: return null
        val shop = MerchantParser.fromMessage(message).ifEmpty {
            // 详情页的收款方有时单独显示在负数金额上一行。
            val first = amounts.first()
            if (first.groupValues[1].isEmpty()) return@ifEmpty ""
            val name = message.substring(0, first.range.first).trim().substringAfterLast('\n')
            MerchantParser.merchantName(name).takeUnless { header.containsMatchIn(it) }.orEmpty()
        }
        val item = PurchaseNote.product(message, shop)
        if (item.isEmpty() && shop.isEmpty()) return null
        return Receipt(time, cents, source, shop, item)
    }
}
