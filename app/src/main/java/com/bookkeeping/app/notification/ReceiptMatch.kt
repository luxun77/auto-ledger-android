package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.data.local.entity.TransactionSource
import com.bookkeeping.app.data.local.entity.TransactionType
import kotlin.math.abs

/** 只存匹配用的短字段，不保留订单、通知正文、账号或订单号。 */
internal data class Receipt(
    val at: Long,
    val cents: Long?,
    val source: String? = null,
    val shop: String = "",
    val product: String = "",
    val label: String = "",
    val category: TransactionCategory = TransactionCategory.OTHER,
)

internal data class ReceiptChange(val before: TransactionEntity, val after: TransactionEntity)

internal object ReceiptMatch {
    const val WINDOW = 90_000L
    private val automatic = setOf("WECHAT", "ALIPAY", "BANK_SMS")
    private val placeholders = setOf("[自动抓取]", "[银行短信]", "[无障碍]", "[OCR]", PurchaseNote.ARRIVAL.trim())

    private fun purchase(tx: TransactionEntity) =
        tx.type == TransactionType.EXPENSE.name && tx.amountCents > 0 && tx.source in automatic &&
            tx.category != TransactionCategory.TRANSFER.name && tx.category != TransactionCategory.INVESTMENT.name &&
            !PendingAmount.isPending(tx)

    private fun matches(tx: TransactionEntity, receipt: Receipt): Boolean {
        if (receipt.source != null && tx.source != receipt.source && tx.source != TransactionSource.BANK_SMS.name) return false
        val delta = abs(tx.timestamp - receipt.at)
        if (receipt.cents == null) return receipt.source == null && delta <= 8_000
        return tx.amountCents == receipt.cents && delta <= WINDOW
    }

    /** 双向唯一。即使两笔里有一笔用户已编辑，也不能把它的商品挪给另一笔。 */
    fun plan(ledger: List<TransactionEntity>, receipts: List<Receipt>): List<ReceiptChange> {
        if (receipts.isEmpty()) return emptyList()
        val candidates = ledger.filter(::purchase)
        val byAmount = candidates.groupBy { it.amountCents }
        val paired = receipts.mapNotNull { r ->
            val pool = if (r.cents == null) candidates else byAmount[r.cents].orEmpty()
            val tx = pool.singleOrNull { matches(it, r) } ?: return@mapNotNull null
            tx to r
        }
        return paired.groupBy({ it.first }, { it.second }).mapNotNull { (tx, hints) ->
            val strong = hints.filter { it.cents != null }
            val hit = (strong.ifEmpty { hints }).singleOrNull() ?: return@mapNotNull null
            change(tx, hit)?.let { ReceiptChange(tx, it) }
        }
    }

    private fun change(tx: TransactionEntity, r: Receipt): TransactionEntity? {
        val blank = tx.merchant.isBlank() && tx.note.trim() in placeholders
        val hinted = PurchaseNote.order(tx)
        val shopOnly = tx.merchant.isNotBlank() &&
            (tx.note.removePrefix(PurchaseNote.ARRIVAL) == tx.merchant || PurchaseNote.learned(tx))
        if (!blank && !hinted && !shopOnly && !PurchaseNote.item(tx)) return null
        if (tx.merchant.isNotBlank() && r.shop.isNotBlank() &&
            AutoMerchant.key(tx.merchant) != AutoMerchant.key(r.shop)) return null
        if (r.cents == null) {
            // 缺金额的订单只能作为不确定提示。不能修改商家、分类或参与习惯学习。
            if ((!blank && !PurchaseNote.routine(tx)) || tx.category != TransactionCategory.OTHER.name || r.label.isBlank()) return null
            return tx.copy(note = PurchaseNote.orderText(tx, "可能是" + r.shop.ifBlank { r.label }))
        }
        val shop = tx.merchant.ifBlank { r.shop }
        val prefix = if (tx.note.startsWith(PurchaseNote.ARRIVAL)) PurchaseNote.ARRIVAL else ""
        val note = when {
            PurchaseNote.item(tx) -> tx.note
            r.product.isNotBlank() && r.product != shop -> prefix + PurchaseNote.fromProduct(shop, r.product, "")
            shopOnly -> tx.note
            shop.isNotBlank() -> prefix + shop
            r.label.isNotBlank() && (blank || hinted && "可能是" in tx.note) -> PurchaseNote.orderText(tx, r.label)
            else -> return null
        }
        val category = if (tx.category != TransactionCategory.OTHER.name) tx.category else {
            val parsed = CategoryClassifier.classify(shop, r.product)
            when {
                parsed != TransactionCategory.OTHER && parsed != TransactionCategory.TRANSFER -> parsed.name
                else -> r.category.name
            }
        }
        return tx.copy(merchant = shop, note = note, category = category).takeIf { it != tx }
    }
}
