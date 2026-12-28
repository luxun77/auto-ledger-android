package com.bookkeeping.app.ui.screen.transactions

import androidx.compose.runtime.Composable
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionEntity
import com.bookkeeping.app.notification.PurchaseNote

@Composable
fun EditTransactionDialog(
    transaction: TransactionEntity,
    onDismiss: () -> Unit,
    onSave: (TransactionEntity, Boolean, String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onIgnore: (() -> Unit)? = null,
) {
    TransactionEntrySheet(
        initialCategory = TransactionCategory.entries.find { it.name == transaction.category } ?: TransactionCategory.OTHER,
        transaction = transaction, onDismiss = onDismiss, onDelete = onDelete, onIgnore = onIgnore,
    ) { cents, type, category, merchant, note, rememberCategory ->
        val updated = transaction.copy(
            amountCents = cents, type = type.name, category = category.name,
            merchant = merchant, note = PurchaseNote.afterEdit(transaction, note),
        )
        onSave(updated, rememberCategory && transaction.merchant.isNotBlank(), transaction.merchant)
    }
}
