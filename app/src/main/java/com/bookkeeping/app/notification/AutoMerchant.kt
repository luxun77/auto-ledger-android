package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType

/** 只补同一笔消费缺失的商家。时间、金额、来源和用户的修改由原记录决定。 */
internal object AutoMerchant {
    private val generated = setOf("[自动抓取] ", "[无障碍] ", "[OCR] ", "[银行短信] ", PurchaseNote.ARRIVAL)

    fun key(raw: String): String =
        raw.trim().lowercase().filter { !it.isWhitespace() && it !in "()（）*·-—._" }

    fun different(a: TransactionEntity, b: TransactionEntity): Boolean =
        a.merchant.isNotBlank() && b.merchant.isNotBlank() && key(a.merchant) != key(b.merchant)

    fun supplement(old: TransactionEntity, incoming: TransactionEntity): TransactionEntity? {
        if (different(old, incoming)) return null
        val supplementShop = old.merchant.isBlank() && incoming.merchant.isNotBlank()
        val supplementItem = PurchaseNote.item(incoming) && !PurchaseNote.item(old)
        // 银行记录先收到订单提示，迟到的空白支付回执仍应保留这项线索。
        if (PurchaseNote.missingShop(old) && PurchaseNote.order(incoming) &&
            old.source != TransactionSource.BANK_SMS.name && incoming.source == TransactionSource.BANK_SMS.name &&
            old.type == incoming.type && old.amountCents == incoming.amountCents &&
            incoming.category != TransactionCategory.TRANSFER.name && incoming.category != TransactionCategory.INVESTMENT.name
        ) return old.copy(note = incoming.note.removePrefix(PurchaseNote.ARRIVAL), category = incoming.category)
        if (!supplementShop && !supplementItem) return null
        if (old.type != TransactionType.EXPENSE.name || old.type != incoming.type ||
            old.amountCents != incoming.amountCents || old.amountCents <= 0) return null
        if (old.source == TransactionSource.MANUAL.name || incoming.source == TransactionSource.MANUAL.name) return null
        if (old.source != incoming.source && incoming.source != TransactionSource.BANK_SMS.name) return null
        val autoPlaceholder = old.merchant.isBlank() &&
            (old.note in generated || PurchaseNote.item(old) || PurchaseNote.order(old))
        val autoMerchant = old.merchant.isNotBlank() &&
            (old.note.removePrefix(PurchaseNote.ARRIVAL) == old.merchant || PurchaseNote.learned(old))
        if (!autoPlaceholder && !autoMerchant) return null
        if (listOf(old, incoming).any { it.category == TransactionCategory.INVESTMENT.name ||
                it.category == TransactionCategory.TRANSFER.name || "红包" in it.note || "转账" in it.note }) return null
        val merchant = old.merchant.ifBlank { incoming.merchant }
        val prefix = if (old.note.startsWith(PurchaseNote.ARRIVAL)) PurchaseNote.ARRIVAL else ""
        return old.copy(
            merchant = merchant,
            note = when {
                PurchaseNote.item(old) -> old.note
                supplementItem -> prefix + incoming.note.removePrefix(PurchaseNote.ARRIVAL)
                else -> prefix + merchant
            },
            category = if (old.category == TransactionCategory.OTHER.name) {
                CategoryClassifier.classify(merchant, if (supplementItem) PurchaseNote.visible(incoming) else "").name
            } else old.category,
        )
    }
}
