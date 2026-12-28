package com.bookkeeping.app.notification.ocr

import com.bookkeeping.app.notification.PurchaseNote
import com.bookkeeping.app.notification.NotificationParser
import com.bookkeeping.app.notification.ReceiptPage
import kotlin.math.roundToLong
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.notification.CategoryClassifier
import com.bookkeeping.app.notification.MerchantParser
import com.bookkeeping.app.notification.SkipRules
import com.bookkeeping.app.notification.withoutAmountGrouping
import java.util.Calendar

/**
 * 从截屏识别出的文字里还原交易。
 *
 * 微信和支付宝的支付页不让第三方无障碍服务读节点，但截屏可以拿到，
 * 所以走「截屏 → OCR → 文本匹配」这条路。判定必须保守：宁可漏，不能把收款记成支出。
 */
object OcrTextParser {

    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
    const val PKG_WECHAT = "com.tencent.mm"

    /** 已经付过钱的语义。金额输入页上不会出现这些词。 */
    private val PAID_HINTS = listOf(
        "支付成功", "付款成功", "转账成功", "已转账", "已支付", "支付完成", "你已转账", "已发出",
    )

    /** 收款/入账语义。命中说明这笔钱是进来的。 */
    private val INCOMING_HINTS = listOf(
        "请收款", "待收款", "待你收款", "待确认收款", "已收钱", "已收款", "已存入零钱",
        "对方已收钱", "向你付款", "向您付款", "已领取", "已收下", "对方已领取",
        "你已收款", "收款成功",
    )

    /** 钱真的到账了（可以记收入）的语义。「待你收款」不算，那只是别人发过来了。 */
    private val INCOME_CONFIRM_HINTS = listOf(
        "已收款", "已存入零钱", "你已收款", "收款成功", "已领取", "已收下", "对方已领取", "已存入",
    )

    /** 只有「我要付钱」页面才有的字样，用来判断这笔钱是支出而不是收款。 */
    private val OUTGOING_MARKERS = listOf(
        "转账金额", "转账说明", "塞钱进红包", "发红包", "红包金额", "普通红包", "单个红包",
    )

    private val RED_PACKET_OUT_HINTS = listOf("发出红包", "红包已发出", "已发出", "你发出了")

    // OCR 常把「¥」认成「Y」，所以符号里带上 Y；金额数字最多 8 位，防止把订单号当金额
    private val AMOUNT_SYMBOL = Regex("""[¥￥Yy]\s*([0-9]{1,8}(?:\.[0-9]{1,2})?)""")
    private val AMOUNT_YUAN = Regex("""([0-9]{1,8}(?:\.[0-9]{1,2})?)\s*元""")
    // 裸小数：前后都不能是数字或小数点，避免把「2024.05.16」这类日期截成金额
    private val AMOUNT_BARE = Regex("""(?<![0-9.])([0-9]{1,7}\.[0-9]{2})(?![0-9.])""")
    // 红包详情页：数字常被 OCR 拆开（「1 国 0 0 元」），从「的红包」到「元」之间只留数字
    private val RED_PACKET_AMOUNT = Regex("""的红包\s*([0-9][^元\n]{0,12}?)\s*元""")

    /** 利率/收益率字样：紧挨在这些词后面的数字不是金额（零钱通「七日年化 1.00%」）。 */
    private val RATE_WORDS = listOf("年化", "收益率", "利率", "利息", "年利率", "七日年化")

    /** 数字后面紧跟百分号（OCR 常把 % 认成 o%）→ 这是利率，不是金额。 */
    private val PERCENT_AFTER = Regex("""^\s*(?:[%％]|[oO0]\s*[%％])""")

    // 详情页上的交易时间：「转账时间 2024年05月16日 09:30:00」「收款时间 2024/05/16 09:30」
    private val TX_TIME = Regex(
        """(20\d{2})\s*[年/\-]\s*(\d{1,2})\s*[月/\-]\s*(\d{1,2})\s*日?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""",
    )

    /**
     * 详情页上所有能读到的交易时间（毫秒）。
     * 用来区分「刚刚发生的交易」和「用户点开的一笔旧账单」——两者页面序列一模一样，
     * 只有时间能分出来。年份不合理（OCR 认错数字）的一律丢掉，宁可不判也不能把新交易当成旧的。
     */
    fun extractTxTimes(text: String): List<Long> {
        val result = mutableListOf<Long>()
        for (m in TX_TIME.findAll(text)) {
            val g = m.groupValues
            val year = g[1].toIntOrNull() ?: continue
            if (year !in 2015..2035) continue
            val month = g[2].toIntOrNull() ?: continue
            val day = g[3].toIntOrNull() ?: continue
            val hour = g[4].toIntOrNull() ?: continue
            val minute = g[5].toIntOrNull() ?: continue
            val second = g[6].toIntOrNull() ?: 0
            if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) continue
            val cal = Calendar.getInstance()
            cal.clear()
            cal.set(year, month - 1, day, hour, minute, second)
            result.add(cal.timeInMillis)
        }
        return result
    }

    /** 页面写着「已过期 / 已退还 / 未接收」——这笔转账早就不算数了。 */
    fun looksLikeExpired(text: String): Boolean =
        text.contains("已过期") || text.contains("已退还") ||
            text.contains("未接收") || text.contains("已失效")

    fun hasIncomingHint(text: String): Boolean = INCOMING_HINTS.any { text.contains(it) }

    fun hasIncomeConfirm(text: String): Boolean = INCOME_CONFIRM_HINTS.any { text.contains(it) }

    fun hasPaidHint(text: String): Boolean = PAID_HINTS.any { text.contains(it) }

    fun hasOutgoingMarker(text: String): Boolean = OUTGOING_MARKERS.any { text.contains(it) }

    /** 这一页是不是支付密码页。是的话，识别结果一律不写日志。 */
    fun hasPasswordHint(text: String): Boolean = text.contains("密码")

    /** 日志用：把命中的关键词列出来。 */
    fun matchedHints(text: String): String {
        val hit = (OUTGOING_MARKERS + PAID_HINTS + INCOMING_HINTS + RED_PACKET_OUT_HINTS)
            .filter { text.contains(it) }
        return if (hit.isEmpty()) "无" else hit.joinToString("/")
    }

    /** 页面上所有像金额的数（去重，带符号/带「元」的排前面）。 */
    fun extractAmounts(text: String, allowBare: Boolean): List<Double> {
        val input = text.withoutAmountGrouping()
        val result = mutableListOf<Double>()
        fun add(v: Double) {
            if (v > 0 && result.none { it == v }) result.add(v)
        }
        fun addMatch(m: MatchResult) {
            val v = m.groupValues[1].toDoubleOrNull() ?: return
            if (isRateLike(input, m)) return
            add(v)
        }
        AMOUNT_SYMBOL.findAll(input).forEach(::addMatch)
        AMOUNT_YUAN.findAll(input).forEach(::addMatch)
        if (allowBare) AMOUNT_BARE.findAll(input).forEach(::addMatch)
        // 红包详情页的金额被拆开时上面三个都匹配不到，这里补一次
        if (text.contains("的红包")) {
            RED_PACKET_AMOUNT.findAll(text).forEach { m ->
                parseSplitAmount(m.groupValues[1])?.let(::add)
            }
        }
        return result
    }

    /** 把被 OCR 拆开的数字（「1 国 0 0」「1 0 0 . 5 0」）还原成一个数。 */
    private fun parseSplitAmount(segment: String): Double? {
        val dot = segment.indexOf('.')
        val normalized = if (dot >= 0) {
            val head = segment.substring(0, dot).filter { it.isDigit() }
            val tail = segment.substring(dot + 1).filter { it.isDigit() }.take(2)
            if (head.isEmpty() || tail.isEmpty()) return null
            "$head.$tail"
        } else {
            segment.filter { it.isDigit() }
        }
        if (normalized.isEmpty() || normalized.length > 8) return null
        return normalized.toDoubleOrNull()?.takeIf { it > 0 }
    }

    /** 这个匹配到的数字是不是利率/百分比（不是金额）。 */
    private fun isRateLike(text: String, m: MatchResult): Boolean {
        // 本身就带「元」的匹配已经是金额了，后面再跟百分号也不该被当成利率
        val last = m.range.last
        val endsWithYuan = last in text.indices && text[last] == '元'
        val end = last + 1
        if (!endsWithYuan && end < text.length &&
            PERCENT_AFTER.find(text.substring(end, minOf(text.length, end + 4))) != null
        ) return true
        val before = text.substring(maxOf(0, m.range.first - 8), m.range.first)
        return RATE_WORDS.any { before.contains(it) }
    }

    /**
     * 截图里是不是我们自己的 App（账单页 / 统计页）。
     * 用户切回本应用看账单时，截屏会拍到自己的界面，上面的金额和微信毫无关系，必须整张作废。
     */
    fun looksLikeOwnApp(text: String): Boolean {
        if (text.contains("点这里选分类") || text.contains("笔待分类")) return true
        // OCR 自检面板：上面摆着上一张图的识别结果，里面的金额和微信毫无关系
        if (text.contains("OCR 自检") || text.contains("选一张截图") || text.contains("金额候选")) return true
        val hasTabBar = text.contains("账单") && text.contains("统计") &&
            text.contains("预算") && text.contains("设置")
        if (!hasTabBar) return false
        return text.contains("本月支出") || text.contains("本月总支出") ||
            text.contains("本年总支出") || text.contains("今日总支出") || text.contains("自动记账")
    }

    /** 第一个金额（保持原有行为：带符号的优先）。 */
    fun extractAmount(text: String, allowBare: Boolean): Double? =
        extractAmounts(text, allowBare).firstOrNull()

    /** 只有唯一候选时才返回，避免在聊天页里挑错金额。 */
    fun pickUnambiguous(values: List<Double>): Double? {
        val distinct = values.filter { it > 0 }.distinct()
        return if (distinct.size == 1) distinct[0] else null
    }

    private val COUNTERPARTY_PATTERNS = listOf(
        Regex("""转账给\s*(\S{1,20})"""),
        Regex("""给\s*(\S{1,20})\s*转账"""),
        Regex("""向\s*(\S{1,20})\s*转账"""),
        Regex("""收款方\s*(\S{1,20})"""),
    )

    /** 转账对象昵称，取不到返回空串。 */
    fun extractCounterparty(text: String): String {
        for (regex in COUNTERPARTY_PATTERNS) {
            val m = regex.find(text) ?: continue
            val name = m.groupValues.getOrNull(1)?.trim()?.trim('，', ',', '。', '.', ' ', '：', ':', '￥', '¥')
            if (!name.isNullOrEmpty() && name.none { it.isDigit() }) return name
        }
        return ""
    }

    /**
     * 写日志前脱敏：
     * - 支付密码页整页不记（返回 null）
     * - 微信号、6 位以上数字（卡号、订单号）打码
     */
    fun sanitizeForLog(text: String): String? {
        if (hasPasswordHint(text)) return null
        var s = text.replace(Regex("""微信号\s*[:：]?\s*\S+"""), "微信号:***")
        s = s.replace(Regex("""\d{6,}"""), "***")
        return s.replace("\n", " ").trim().take(600)
    }

    /**
     * 严格解析：只有文本里明确带「已付款」语义、且没有收款语义时才返回一笔支出。
     * 微信转账/红包的主流程不走这里（由页面序列确认付款），这里用于支付宝候选页和兜底。
     */
    fun parse(packageName: String, text: String): TransactionEntity? {
        if (text.isBlank() || hasPasswordHint(text)) return null
        val source = when (packageName) {
            PKG_ALIPAY -> TransactionSource.ALIPAY
            PKG_WECHAT -> TransactionSource.WECHAT
            else -> return null
        }
        if (SkipRules.shouldSkip(text)) return null
        if (hasIncomingHint(text)) return null
        if (!hasPaidHint(text)) return null

        val amount = extractAmount(text, allowBare = true) ?: return null
        if (amount <= 0) return null

        if (ReceiptPage.isDetail(text)) return null
        val payment = NotificationParser.withoutPromotion(text)
        val isRedPacket = payment.contains("红包")
        val merchant = if (isRedPacket) "" else extractMerchant(payment)
        return TransactionEntity(
            amountCents = (amount * 100).roundToLong(),
            type = TransactionType.EXPENSE.name,
            category = if (isRedPacket) TransactionCategory.TRANSFER.name
            else CategoryClassifier.classify(merchant, payment).name,
            merchant = merchant,
            note = if (isRedPacket) "[OCR] 发出红包" else PurchaseNote.payment(merchant, payment, "[OCR] "),
            source = source.name,
            account = if (source == TransactionSource.ALIPAY) "支付宝" else "微信",
            timestamp = System.currentTimeMillis(),
        )
    }

    fun extractMerchant(text: String): String = MerchantParser.fromPaymentPage(text)
}
