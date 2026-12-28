package com.bookkeeping.app.notification

import kotlin.math.roundToLong
import android.content.Context
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType

// 解析支付宝 / 微信通知文本，提取金额、收支方向、商户名。
//
// 通知格式示例（虚构数据）
//   - 支付宝通用支出：  text="你有一笔 88.00 元的支出，点此查看详情"
//   - 支付宝基金定投：  title="基金定投扣款成功消息通知"
//                      text="你的基金示例指数A定投成功，定投金额为10.00元"
//   - 微信主动付款：   title="微信支付"   text="向 麦当劳 付款 12.30 元"
//   - 银行 App 动账：  title="中国农业银行" text="您尾号为0000的农行借记卡于...发生一笔支出12.34元"
object NotificationParser {

    private val SUMMARY_PREFIX = Regex("""^\[\d+条\]\s*""")

    private const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
    private const val PKG_WECHAT = "com.tencent.mm"

    private val AMOUNT_REGEX_SYMBOL = Regex("""[¥￥]\s*([0-9]+(?:\.[0-9]{1,2})?)""")
    private val AMOUNT_REGEX_YUAN = Regex("""([0-9]+(?:\.[0-9]{1,2})?)\s*元""")

    // 支付回执尾部常带“领取红包”等活动文案，不能把消费判成转账。
    private val marketing = Regex("""[,，。！!；;\s]{0,4}(?:(?:点击|点此|查看并|有机会|可|去|立即|快来|再|最高)?(?:领取|领|抢|瓜分|抽取|抽|赢取|可得|获得|抵扣|使用|享受|已抵扣|已用|已使用)(?:[^\n，,。]{0,14})?(?:红包|优惠券)|红包(?:已抵扣|抵扣|优惠|活动|奖励|可领|立减)|支付有礼|付款有礼|支付后有礼)[^\n]*""")
    internal fun withoutPromotion(text: String): String =
        if (text.contains("红包") || text.contains("有礼")) marketing.replace(text, "") else text

    private val INCOME_KEYWORDS = listOf(
        "成功收款", "收款成功", "已收款", "您已收款",
        "到账", "已到账", "到帐",
        "收款￥", "入账",
        "收到转账", "收到红包", "转账到账",
        "向你付款", "向您付款",
        "退款", "返现",
    )

    private val INCOMING_TRANSFER = Regex("""收到\s*[^，,。¥￥\n]{1,40}?\s*的转账""")
    private val COLLECTION = Regex("""收款(?!方|商户|人|码|账户|账号|单位|机构|方式)""")

    private val EXPENSE_KEYWORDS = listOf(
        "付款成功", "成功付款", "已付款", "您已付款",
        "支付成功", "已支付", "您已支付",
        "扣款", "扣费", "已扣款",
        "消费",
        "支出", "的支出",
    )

    // 这些通知里也有「N 元」，但钱一分没动：余额提醒、优惠广告、账单提醒。
    // 例如：「电费余额已不足30.00元」被记成 30 元支出，「领券最高省10元」被记成 10 元支出。
    private val NOT_MONEY_HINTS = listOf(
        "余额不足", "余额提醒", "余额已不足", "请及时查看", "如已交费请忽略", "如已缴费请忽略",
        "最高省", "领券", "立减", "优惠券", "可分", "返现券", "收益已更新", "收益更新",
        "新账单", "待支付", "待还款",
    )

    /**
     * 最近一次 parse 没入账的原因，给诊断日志用。只在 parse 返回 null 时有值；
     * 每次调用开头会清空。
     */
    @Volatile
    var lastReject: String? = null
        private set

    // 标题里带这些词的才是「支付/动账通知」，微信聊天消息的标题是人名，不会命中
    private val PAYMENT_TITLE_HINTS = listOf(
        "微信支付", "支付宝", "支付", "收款", "账单", "交易", "动账", "银行",
    )
    // 正文里必须有「钱确实动了」的意思
    private val MONEY_MOVED_HINTS = listOf(
        "付款", "支付", "扣款", "扣费", "支出", "消费", "转账", "收款", "红包", "到账", "入账",
    )

    /**
     * 这条通知是不是「钱确实动了，只是 App 没读出金额」。
     * 是的话要记一笔待确定让用户看见，而不是只在日志里写一行。
     * 判据故意保守：标题必须是支付/动账类通知，正文必须有钱动的字样。
     * 微信聊天消息（「借我 100 块」）不会命中，不会给用户制造噪音。
     */
    fun looksLikeUnreadablePayment(title: String?, text: String?, reason: String?): Boolean {
        if (reason != "没读到金额" && reason != "金额为 0") return false
        val t = title.orEmpty()
        if (PAYMENT_TITLE_HINTS.none { t.contains(it) }) return false
        val s = t + " " + text.orEmpty()
        return MONEY_MOVED_HINTS.any { s.contains(it) }
    }

    private fun reject(reason: String): TransactionEntity? {
        lastReject = reason
        return null
    }

    fun parse(
        packageName: String,
        title: String?,
        text: String?,
        timestampMs: Long,
        context: Context? = null,
    ): TransactionEntity? {
        lastReject = null
        val source = when (packageName) {
            PKG_ALIPAY -> TransactionSource.ALIPAY
            PKG_WECHAT -> TransactionSource.WECHAT
            // 银行 App 的动账通知：复用短信解析逻辑（认银行名 + 金额 + 收支方向）
            else -> {
                // 银行 App 的动账通知：正文在前、标题在后。
                // 标题里常带日期（如「05月16日」），放在前面会把正文里的真实交易时间盖掉。
                val bankText = "${text.orEmpty()}\n${title.orEmpty()}".trim()
                if (bankText.isBlank()) return reject("内容为空")
                val entity = SmsParser.parse(null, bankText, timestampMs, context)
                if (entity == null) lastReject = "不是银行动账（不是微信/支付宝，也没匹配到银行）"
                return entity
            }
        }
        val raw = "${title.orEmpty()} ${text.orEmpty()}".trim()
        val full = withoutPromotion(SUMMARY_PREFIX.replace(raw, "")).trim()
        return parseCore(full, source, timestampMs, context)
    }

    private fun parseCore(
        full: String,
        source: TransactionSource,
        timestampMs: Long,
        context: Context?,
    ): TransactionEntity? {
        if (full.isBlank()) return reject("内容为空")

        // 用户自己设的「这类不记」
        if (context != null && IgnoreRules.shouldIgnore(context, full)) return reject("用户设了「这类不记」")
        // 基金赎回 / 卖出 / 分红：钱回来了，不记
        if (InvestmentRules.isInflow(full)) return reject("基金赎回/分红：钱回来了，不记")
        // 基金定投 / 理财买入：记成「投资」，不算日常支出
        val isInvestment = InvestmentRules.isOutflow(full)
        // 信用卡还款、提现、退款这类资产转移不记
        if (!isInvestment && SkipRules.shouldSkip(full)) return reject("资产转移（还款/提现/退款），不记")

        // 余额提醒和优惠广告：金额正则找得到「N 元」，但钱没动，先拦掉
        if (NOT_MONEY_HINTS.any { full.contains(it) }) {
            return reject("余额提醒/优惠广告，不是消费")
        }

        if (listOf("支付失败", "付款失败", "扣款失败", "交易失败", "支付未完成", "请向", "请付款", "支付已取消", "等待付款", "待付款", "验证码").any { it in full }) {
            return reject("交易未完成或非交易消息")
        }
        val amountYuan = extractAmount(full.withoutAmountGrouping()) ?: return reject("没读到金额")
        if (amountYuan <= 0) return reject("金额为 0")

        val type = when {
            isInvestment -> TransactionType.EXPENSE
            INCOMING_TRANSFER.containsMatchIn(full) || INCOME_KEYWORDS.any { full.contains(it) } -> TransactionType.INCOME
            EXPENSE_KEYWORDS.any { full.contains(it) } -> TransactionType.EXPENSE
            MerchantParser.isDirectedPayment(full) || "付款给" in full || "支付给" in full ||
                "付款至" in full || "支付至" in full -> TransactionType.EXPENSE
            COLLECTION.containsMatchIn(full) -> TransactionType.INCOME
            // 没有任何动账字样：不是消费，不记（v1.20）。
            // 以前这里默认按支出记，于是「余额不足30元」「最高省10元」都成了账单。
            else -> return reject("没有付款/扣款/收款这类动账字样")
        }

        val merchant = if (isInvestment) "" else MerchantParser.fromMessage(full)
        val category = if (isInvestment) {
            TransactionCategory.INVESTMENT
        } else {
            CategoryClassifier.classify(merchant, full)
        }

        return TransactionEntity(
            amountCents = (amountYuan * 100).roundToLong(),
            type = type.name,
            category = category.name,
            merchant = merchant,
            // 投资类的备注保留基金名，用来区分「两个基金各 10 元」这种同金额不同基金的情况
            note = when {
                isInvestment -> "[投资] " + full.take(60)
                "转账" in full -> if (merchant.isBlank()) "转账" else "转账 · $merchant"
                "红包" in full -> if (merchant.isBlank()) "红包" else "红包 · $merchant"
                "退款" in full -> if (merchant.isBlank()) "退款" else "退款 · $merchant"
                else -> PurchaseNote.payment(merchant, full)
            },
            source = source.name,
            account = if (source == TransactionSource.ALIPAY) "支付宝" else "微信",
            timestamp = timestampMs,
        )
    }

    private fun extractAmount(text: String): Double? {
        AMOUNT_REGEX_SYMBOL.find(text)?.let {
            return it.groupValues[1].toDoubleOrNull()
        }
        AMOUNT_REGEX_YUAN.find(text)?.let {
            return it.groupValues[1].toDoubleOrNull()
        }
        return null
    }
}
