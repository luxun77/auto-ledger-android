package com.bookkeeping.app.ui.screen.transactions

/**
 * 把抓取到的原始文本洗成一眼能看懂的样子。
 *
 * 抓回来的备注长这样：「[自动抓取] 微信支付 [2条]微信支付: 已支付¥22.00，点此查看详情」。
 * 直接摆在列表里既占地方又认不出是哪一笔，这里去掉抓取前缀、折叠前缀和广告尾巴。
 */
object TransactionText {

    private val CAPTURE_PREFIX = Regex("""^\[(自动抓取|OCR|无障碍|银行短信|通知|投资)(?:·到达时间)?\]\s*""")
    private val GROUP_PREFIX = Regex("""^\[\d+条\]\s*[^:：]{0,20}[:：]\s*""")
    private val AD_TAIL = Regex("""[，,。.]?\s*(点此查看详情|详情请点击|点击查看详情|查看详情|查看并领取红包|立即查看).*$""")
    private val TRAILING_AMOUNT = Regex("""\s*[¥￥]?\s*\d+(?:\.\d{1,2})?\s*元?\s*$""")
    private val LEADING_CHANNEL = Regex("""^(微信支付|支付宝通知|支付宝|微信收款|微信)\s*""")

    /** 备注正文：去掉抓取前缀、折叠前缀和广告尾巴。 */
    fun body(note: String): String {
        var s = note.trim()
        s = CAPTURE_PREFIX.replace(s, "")
        s = GROUP_PREFIX.replace(s, "")
        s = AD_TAIL.replace(s, "")
        return s.trim()
    }

    /**
     * 列表标题：优先用商户名；没有商户名就从备注里提炼。
     * 金额已经在右边单独显示了，标题里再带一遍只会更乱，所以把结尾的金额去掉。
     */
    fun title(merchant: String, note: String, categoryName: String): String {
        val m = merchant.trim()
        if (m.isNotBlank()) return m
        val b = body(note)
        if (b.isBlank()) return categoryName
        val withoutAmount = TRAILING_AMOUNT.replace(b, "").trim()
        return withoutAmount.ifBlank { b }
    }

    /** 标题只剩渠道名（「微信支付」「支付宝」）时，副标题不用再重复一遍。 */
    fun isChannelOnly(text: String): Boolean =
        LEADING_CHANNEL.replace(text, "").isBlank()
}
