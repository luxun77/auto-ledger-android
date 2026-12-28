package com.bookkeeping.app.notification.accessibility

import com.bookkeeping.app.notification.PurchaseNote
import kotlin.math.roundToLong
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import com.bookkeeping.app.notification.CategoryClassifier
import com.bookkeeping.app.notification.MerchantParser

/**
 * 微信「支付成功 / 付款成功」页识别。
 *
 * 解决的问题：微信扫码付款（含付款码被商家扫）不发系统通知，通知监听抓不到，
 * 只有读支付成功页才能补上。这是「微信扫码记不上」缺口的唯一自动解法。
 *
 * 判定思路（v1，拿到真机节点树后再收紧）：
 *   1. 页面文本含「支付成功 / 付款成功 / 已支付」
 *   2. 排除转账、红包、收款、退款、账单详情等页面
 *   3. 提取金额（取第一个带 ¥ 的数字）
 *   4. 商户名 = 排除金额、时间、按钮、支付方式等已知文案后的第一个有意义文本
 *
 * 安全性：本提取器只读节点文本，不做点击、不注入手势、不截图。
 */
class WechatPaymentSuccessExtractor : AccessibilityExtractor {

    override val packageName: String = AccessibilityCaptureService.PKG_WECHAT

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
            source = TransactionSource.WECHAT.name,
            account = account,
            timestamp = System.currentTimeMillis(),
        )
    }

    private fun extractAccount(allText: String): String {
        val hit = ACCOUNT_HINTS.firstOrNull { allText.contains(it) } ?: return "微信"
        return hit
    }

    companion object {
        private val SUCCESS_HINTS = listOf("支付成功", "付款成功", "已支付")
        private val EXCLUDE_HINTS = listOf(
            "转账", "红包", "已收钱", "待确认", "收款成功", "已收款",
            "退款", "账单详情", "对账单", "零钱明细", "账单",
        )
        private val ACCOUNT_HINTS = listOf(
            "零钱通", "零钱", "储蓄卡", "信用卡", "银行卡",
        )
    }
}
