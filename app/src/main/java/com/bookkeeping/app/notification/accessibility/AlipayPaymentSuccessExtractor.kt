package com.bookkeeping.app.notification.accessibility

import com.bookkeeping.app.notification.PurchaseNote
import kotlin.math.roundToLong
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.notification.CategoryClassifier
import com.bookkeeping.app.notification.MerchantParser

/**
 * 支付宝「付款成功」页识别。
 *
 * 支付宝虽然通知覆盖较好，但付款成功页能拿到商户名和支付方式，
 * 分类比纯通知文本更准。同一笔交易由通知和页面同时抓到时，
 * 仓储层 60 秒同来源同金额去重会保证只入账一次。
 */
class AlipayPaymentSuccessExtractor : AccessibilityExtractor {

    override val packageName: String = AccessibilityCaptureService.PKG_ALIPAY

    override fun extract(allText: String): TransactionEntity? {
        if (allText.isEmpty()) return null

        if (SUCCESS_HINTS.none { allText.contains(it) }) return null
        if (EXCLUDE_HINTS.any { allText.contains(it) }) return null

        val amount = extractAmountYuan(allText) ?: return null
        if (amount <= 0) return null

        val merchant = MerchantParser.fromPaymentPage(allText)
        val account = extractAccount(allText)

        return TransactionEntity(
            amountCents = (amount * 100).roundToLong(),
            type = TransactionType.EXPENSE.name,
            category = CategoryClassifier.classify(merchant, allText).name,
            merchant = merchant,
            note = PurchaseNote.payment(merchant, allText, "[无障碍] "),
            source = TransactionSource.ALIPAY.name,
            account = account,
            timestamp = System.currentTimeMillis(),
        )
    }

    private fun extractAccount(allText: String): String {
        val hit = ACCOUNT_HINTS.firstOrNull { allText.contains(it) } ?: return "支付宝"
        return hit
    }

    companion object {
        private val SUCCESS_HINTS = listOf("付款成功", "支付成功", "已付款")
        private val EXCLUDE_HINTS = listOf(
            "转账", "红包", "收款成功", "已收款", "退款", "账单详情", "对账单", "账单",
        )
        private val ACCOUNT_HINTS = listOf(
            "花呗", "余额宝", "余额", "储蓄卡", "信用卡", "银行卡",
        )
    }
}
