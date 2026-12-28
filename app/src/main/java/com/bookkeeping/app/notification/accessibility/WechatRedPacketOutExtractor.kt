package com.bookkeeping.app.notification.accessibility

import kotlin.math.roundToLong
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType

/**
 * 微信「发出红包」的支出页识别。
 *
 * 判定：页面含「红包」，含发出语义（已发出 / 红包已发出 / 发送成功），
 * 且不含收到语义（已存入零钱 / 已领取，那是 WechatRedPacketExtractor 的活）。
 */
class WechatRedPacketOutExtractor : AccessibilityExtractor {

    override val packageName: String = AccessibilityCaptureService.PKG_WECHAT

    override fun extract(allText: String): TransactionEntity? {
        if (allText.isEmpty()) return null
        if (!allText.contains("红包")) return null

        if (INCOME_HINTS.any { allText.contains(it) }) return null
        if (OUT_HINTS.none { allText.contains(it) }) return null

        val amount = extractAmountYuan(allText) ?: return null
        if (amount <= 0) return null

        return TransactionEntity(
            amountCents = (amount * 100).roundToLong(),
            type = TransactionType.EXPENSE.name,
            category = TransactionCategory.TRANSFER.name,
            merchant = "",
            note = "[无障碍] 微信发出红包",
            source = TransactionSource.WECHAT.name,
            account = "微信",
            timestamp = System.currentTimeMillis(),
        )
    }

    companion object {
        private val OUT_HINTS = listOf(
            "红包已发出", "已发出", "你发出了", "发送成功", "已发送",
        )
        private val INCOME_HINTS = listOf(
            "已存入零钱", "已领取", "已收下", "对方已领取", "恭喜发财",
        )
    }
}
