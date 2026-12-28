package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionEntity

internal object PaymentDetails {
    private val amount = Regex("""[¥￥]\s*(\d+(?:\.\d{1,2})?)(?![\d.])|(?<![\d.])(\d+(?:\.\d{1,2})?)\s*元""")

    /** 从同一条真实支付的扩展字段补全。扩展字段绝不能改变钱数或方向。 */
    fun complete(tx: TransactionEntity, extras: List<String>): TransactionEntity {
        if (extras.isEmpty() || tx.type != "EXPENSE" || tx.category == "INVESTMENT" || tx.category == "TRANSFER") return tx
        val useful = extras.filter { part ->
            val clean = part.withoutAmountGrouping()
            val amounts = amount.findAll(clean).map {
                runCatching {
                    it.groupValues[1].ifEmpty { it.groupValues[2] }.toBigDecimal().movePointRight(2).longValueExact()
                }.getOrNull()
            }.toSet()
            (amounts.isEmpty() || amounts == setOf(tx.amountCents)) &&
                listOf("验证码", "密码", "红包", "转账", "退款", "待支付", "笔交易", "条消息").none { it in clean }
        }
        val shops = useful.map { MerchantParser.fromMessage(it) }.filter { it.isNotBlank() }.distinct()
        val products = useful.map { PurchaseNote.product(it, tx.merchant) }.filter { it.isNotBlank() }.distinct()
        if (shops.size > 1 || products.size > 1) return tx
        val shop = shops.singleOrNull().orEmpty()
        val item = products.singleOrNull()?.takeUnless { it == shop }.orEmpty()
        return AutoMerchant.supplement(tx, tx.copy(merchant = shop,
            note = PurchaseNote.fromProduct(shop, item, "[自动抓取] "))) ?: tx
    }
}
