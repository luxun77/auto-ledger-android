package com.bookkeeping.app.notification

import kotlin.math.roundToLong
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import java.util.Calendar

// 解析银行短信文本，提取金额、收支方向、银行、卡尾号。
//
// 典型样本：
//   【工商银行】您尾号1234的工银信用卡，于06月15日18:30消费人民币25.00元，余额1234.56元
//   【招商银行】您尾号1234招行一卡通06月15日15:20消费人民币25.00元
//   【建设银行】您尾号5678账户12月25日 工资到账人民币 8000.00元
//   【中国银行】您尾号9876账户 06月15日 转入人民币 500.00元
//
// 设计原则：不能确定收支方向的短信跳过（避免把验证码、广告短信误入库）。
object SmsParser {

    // 银行简称 → 标准全称（用于提取银行名 + 区分非银行短信）
    // 顺序：长的在前，避免 "工行" 命中前 "工商银行" 没匹配上
    private val BANK_NAMES = linkedMapOf(
        "工商银行" to "工商银行",
        "招商银行" to "招商银行",
        "建设银行" to "建设银行",
        "中国银行" to "中国银行",
        "农业银行" to "农业银行",
        "交通银行" to "交通银行",
        "邮政储蓄银行" to "邮政储蓄银行",
        "邮储银行" to "邮政储蓄银行",
        "中信银行" to "中信银行",
        "光大银行" to "光大银行",
        "民生银行" to "民生银行",
        "浦发银行" to "浦发银行",
        "平安银行" to "平安银行",
        "广发银行" to "广发银行",
        "兴业银行" to "兴业银行",
        "华夏银行" to "华夏银行",
        "工行" to "工商银行",
        "招行" to "招商银行",
        "建行" to "建设银行",
        "中行" to "中国银行",
        "农行" to "农业银行",
        "交行" to "交通银行",
    )

    // 金额：要求带 "元"，可选 "人民币" 前缀。避免误匹配日期数字
    private val AMOUNT_REGEX = Regex("""(?:人民币)?\s*([0-9]+(?:\.[0-9]{1,2})?)\s*元""")

    // 卡尾号 / 账户尾号
    // 兼容「尾号1234」「尾号为1234」「尾号是1234」几种写法（农行 App 通知用的是后两种）
    private val CARD_NO_REGEX = Regex("""尾号\s*[为是]?\s*(\d{4})""")

    // 交易时间：银行短信 / App 通知正文里通常带着，例：「于05月16日09:30发生一笔支出12.34元」
    // 也兼容「06月15日18:30」「5月16日09时30分」「2026年05月16日09:30」
    private val TX_TIME_REGEX = Regex(
        """(?:(\d{4})年)?(\d{1,2})月(\d{1,2})日\s*(\d{1,2})\s*(?:[:：]|时|点)\s*(\d{1,2})?"""
    )

    // 时间语境黑名单：这些词后面跟着的日期是「账单日 / 还款日 / 有效期」，不是交易发生时间。
    // 匹配点前面 CONTEXT_LOOKBACK 个字里出现这些词 → 这个候选不算交易时间。
    private val NON_TX_TIME_CONTEXTS =
        listOf("账单日", "最后还款日", "还款日", "有效期", "到期日", "账单")

    // 语境检查往前看多少个字
    private const val CONTEXT_LOOKBACK = 10

    private const val ONE_HOUR_MS = 60 * 60_000L
    private const val TWO_DAYS_MS = 48 * 60 * 60_000L

    // 收入关键词
    private val INCOME_KEYWORDS = listOf(
        "存入", "转入", "到账", "到帐",
        "退款", "返款", "返现",
        "工资", "薪资", "薪水",
        "收入", "收款成功", "已收款",
        "代发", "汇入", "汇款",
    )

    // 支出关键词
    private val EXPENSE_KEYWORDS = listOf(
        "消费", "支出", "支付",
        "扣款", "扣除", "扣费",
        "转出", "汇出",
        "取款", "ATM取款", "ATM 取款", "提现",
        "缴费", "还款",  // 还款是支出
    )

    fun parse(
        sender: String?,
        body: String,
        timestampMs: Long,
        context: android.content.Context? = null,
    ): TransactionEntity? {
        if (body.isBlank() || listOf("验证码", "动态码", "支付失败", "扣款失败", "交易失败").any { it in body }) return null
        // 用户自己设的「这类不记」
        if (context != null && IgnoreRules.shouldIgnore(context, body)) return null
        // 基金赎回 / 卖出 / 分红：钱回来了，不记
        if (InvestmentRules.isInflow(body)) return null
        // 基金定投 / 理财买入：记成「投资」
        val isInvestment = InvestmentRules.isOutflow(body)
        // 信用卡还款、提现、退款这类资产转移不记
        if (!isInvestment && SkipRules.shouldSkip(body)) return null

        // 1. 识别银行（不是银行短信直接返回 null）
        val bank = detectBank(body) ?: return null

        // 2. 提金额
        val amountYuan = extractAmount(body.withoutAmountGrouping()) ?: return null
        if (amountYuan <= 0) return null

        // 3. 判收支方向。无法确定时返回 null（避免误入库验证码等）
        val type = when {
            isInvestment -> TransactionType.EXPENSE
            INCOME_KEYWORDS.any { body.contains(it) } -> TransactionType.INCOME
            EXPENSE_KEYWORDS.any { body.contains(it) } -> TransactionType.EXPENSE
            "收款" in body -> TransactionType.INCOME
            else -> return null
        }

        // 4. 提卡尾号，组装账户名
        val cardLast4 = CARD_NO_REGEX.find(body)?.groupValues?.get(1).orEmpty()
        val account = if (cardLast4.isNotEmpty()) "$bank ($cardLast4)" else bank

        // 5. 自动分类（基于短信正文：能识别"工资到账"→SALARY、"加油"→TRANSPORT 等）
        val merchant = if (isInvestment) "" else MerchantParser.fromMessage(body)
        val category = if (isInvestment) {
            TransactionCategory.INVESTMENT
        } else {
            CategoryClassifier.classify(merchant = merchant, contextText = body)
        }

        // 时间戳 + 这个时间戳可不可靠（正文里没写交易时间时，用的是到达时间）
        val txTime = resolveTransactionTime(body, timestampMs)

        // 只有投资去重要用到原文片段，普通消费不保存银行通知正文。
        val noteText = Regex("""尾号\s*[为是]?\s*\d{4}""").replace(body, "尾号****")

        return TransactionEntity(
            amountCents = (amountYuan * 100).roundToLong(),
            type = type.name,
            category = category.name,
            merchant = merchant,
            // 时间不可靠时在备注里标出来：去重窗口要跟着放宽（见 TransactionRepository）
            note = when {
                isInvestment && txTime.reliable -> "[投资] " + noteText.take(60)
                isInvestment -> "[投资·到达时间] " + noteText.take(60)
                else -> {
                    val prefix = if (txTime.reliable) "" else PurchaseNote.ARRIVAL
                    val fallback = if (txTime.reliable) "[银行短信] " else ""
                    val kind = listOf("转账", "红包", "退款").firstOrNull { it in body }
                    prefix + if (kind == null) PurchaseNote.payment(merchant, body, fallback)
                        else kind + if (merchant.isBlank()) "" else " · " + merchant
                }
            },
            source = TransactionSource.BANK_SMS.name,
            account = account,
            // 正文里写了交易时间就用它，否则退回通知/短信的到达时间
            timestamp = txTime.millis,
        )
    }

    // 正文里带了交易时间就用它：同一笔消费被 App 通知和短信各报一次时，两条记录的时间几乎相同，
    // 能正确去重；短信延迟到达时，记录也不会落到错误的日期或月份。
    // 解析不出来、或结果离谱（未来 / 两天以前）时，退回到达时间。
    internal fun parseTransactionTime(body: String, fallbackMs: Long): Long =
        resolveTransactionTime(body, fallbackMs).millis

    // 交易时间解析结果：
    //   millis   = 最终写进记录的时间戳
    //   reliable = 这个时间戳是不是真的交易时间
    //              true  = 正文里写着交易时间
    //              false = 正文里没有交易时间（或只有账单日 / 还款日这种语境），用的是到达时间
    internal data class TxTime(val millis: Long, val reliable: Boolean)

    // 解析正文里的交易时间，并说明这个时间可不可靠。
    // 不可靠的记录（时间戳 = 到达时间）去重时要用更宽的窗口，
    // 否则银行消息晚到几分钟就会被当成新的一笔，重复入账（v11）。
    internal fun resolveTransactionTime(body: String, fallbackMs: Long): TxTime {
        for (m in TX_TIME_REGEX.findAll(body)) {
            // 「账单日 / 最后还款日 / 有效期」这些语境里的日期不是交易时间，跳过继续找下一个
            if (isNonTransactionTimeContext(body, m.range.first)) continue
            val parsed = parseMatchedTime(m, fallbackMs)
            // 解析出来的时刻离谱（未来 / 两天以前）→ 退回到达时间
            return if (parsed == null) TxTime(fallbackMs, false) else TxTime(parsed, true)
        }
        return TxTime(fallbackMs, false)
    }

    // 匹配点前面一小段文字里有没有「账单日 / 还款日 / 有效期」这类语境
    private fun isNonTransactionTimeContext(body: String, matchStart: Int): Boolean {
        val from = (matchStart - CONTEXT_LOOKBACK).coerceAtLeast(0)
        if (from >= matchStart) return false
        val window = body.substring(from, matchStart)
        return NON_TX_TIME_CONTEXTS.any { window.contains(it) }
    }

    // 把匹配到的「月+日+时:分」换算成时间戳。离谱（未来 / 两天以前）返回 null。
    private fun parseMatchedTime(m: MatchResult, fallbackMs: Long): Long? =
        runCatching {
            val year = m.groupValues[1].toIntOrNull()
                ?: Calendar.getInstance().get(Calendar.YEAR)
            val month = m.groupValues[2].toInt()
            val day = m.groupValues[3].toInt()
            val hour = m.groupValues[4].toInt()
            val minute = m.groupValues[5].toIntOrNull() ?: 0
            val cal = Calendar.getInstance().apply {
                clear()
                set(year, month - 1, day, hour, minute, 0)
            }
            var t = cal.timeInMillis
            // 跨年：1 月收到写着「12月31日」的短信
            if (t > fallbackMs + ONE_HOUR_MS) {
                cal.add(Calendar.YEAR, -1)
                t = cal.timeInMillis
            }
            if (t > fallbackMs + ONE_HOUR_MS || t < fallbackMs - TWO_DAYS_MS) null else t
        }.getOrNull()

    private fun detectBank(body: String): String? {
        for ((keyword, fullName) in BANK_NAMES) {
            if (body.contains(keyword)) return fullName
        }
        return null
    }

    private fun extractAmount(body: String): Double? {
        // 找所有金额，取第一个（通常第一个就是交易金额，"余额"在后面）
        return AMOUNT_REGEX.find(body)?.groupValues?.get(1)?.toDoubleOrNull()
    }
}
