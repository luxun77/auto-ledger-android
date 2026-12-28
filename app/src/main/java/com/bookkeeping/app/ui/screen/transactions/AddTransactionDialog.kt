package com.bookkeeping.app.ui.screen.transactions

import androidx.compose.runtime.Composable
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.data.local.entity.TransactionType

@Composable
fun AddTransactionDialog(
    initialCategory: TransactionCategory = TransactionCategory.FOOD,
    onDismiss: () -> Unit,
    onConfirm: (Double, TransactionType, TransactionCategory, String, String) -> Unit,
) {
    TransactionEntrySheet(initialCategory, onDismiss = onDismiss) { cents, type, category, merchant, note, _ ->
        onConfirm(cents / 100.0, type, category, merchant, note)
    }
}
