package com.bookkeeping.app.notification.accessibility

import kotlin.math.roundToLong
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType

/**
 * 微信「转账给他人」的支出页识别。
 *
 * 微信个人转账不发系统通知，只能读页面。
 * 判定：页面含「转账」，含支出语义（转账给 / 已转账 / 转账成功），
 * 且不含收款语义（已收钱 / 已存入零钱等，那是 WechatTransferExtractor 的活）。
 */
class WechatTransferOutExtractor : AccessibilityExtractor {

    override val packageName: String = AccessibilityCaptureService.PKG_WECHAT

    override fun extract(allText: String): TransactionEntity? {
        if (allText.isEmpty()) return null
        if (!allText.contains("转账")) return null
        if (allText.contains("红包")) return null

        if (INCOME_HINTS.any { allText.contains(it) }) return null
        if (OUT_HINTS.none { allText.contains(it) }) return null

        val amount = extractAmountYuan(allText) ?: return null
        if (amount <= 0) return null

        val counterparty = extractCounterparty(allText)

        return TransactionEntity(
            amountCents = (amount * 100).roundToLong(),
            type = TransactionType.EXPENSE.name,
            category = TransactionCategory.TRANSFER.name,
            merchant = counterparty,
            note = "[无障碍] 微信转账支出",
            source = TransactionSource.WECHAT.name,
            account = "微信",
            timestamp = System.currentTimeMillis(),
        )
    }

    private fun extractCounterparty(allText: String): String {
        for (regex in COUNTERPARTY_PATTERNS) {
            val m = regex.find(allText) ?: continue
            val name = m.groupValues.getOrNull(1)?.trim()?.trim('，', ',', '。', '.', ' ', '：', ':')
            if (!name.isNullOrEmpty()) return name
        }
        return ""
    }

    companion object {
        private val OUT_HINTS = listOf(
            "已转账", "转账成功", "你已转账", "已支付", "支付成功",
        )
        private val INCOME_HINTS = listOf(
            "已收钱", "已收款", "已存入零钱", "已存入", "对方已收钱",
            "待确认收款", "请收钱", "向你付款", "向您付款",
        )
        private val COUNTERPARTY_PATTERNS = listOf(
            Regex("""转账给\s*(\S{1,20})"""),
            Regex("""给\s*(\S{1,20})\s*转账"""),
            Regex("""向\s*(\S{1,20})\s*转账"""),
        )
    }
}
