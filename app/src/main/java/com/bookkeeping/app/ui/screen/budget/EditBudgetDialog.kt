package com.bookkeeping.app.ui.screen.budget

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.ui.screen.transactions.TransactionCategoryPillGrid
import com.bookkeeping.app.ui.sound.UiSound
import com.bookkeeping.app.ui.theme.IosAmountField
import com.bookkeeping.app.ui.theme.IosColor
import com.bookkeeping.app.ui.theme.IosSheet
import com.bookkeeping.app.ui.theme.IosText
import java.util.Locale

// 编辑预算面板（方案 A 的 iOS 底部面板）
// pickCategory = true：选分类 + 输金额；false：仅输金额（用于总预算）
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditBudgetDialog(
    title: String,
    initialYuan: Double = 0.0,
    pickCategory: Boolean = false,
    excludeCategories: Set<TransactionCategory> = emptySet(),
    initialCategory: TransactionCategory? = null,
    onDismiss: () -> Unit,
    onConfirm: (category: TransactionCategory?, yuan: Double) -> Unit,
) {
    val context = LocalContext.current

    var amountText by remember {
        mutableStateOf(if (initialYuan > 0) String.format(Locale.US, "%.2f", initialYuan) else "")
    }
    var selectedCategory by remember { mutableStateOf(initialCategory) }

    val amount = amountText.toDoubleOrNull()
    val amountValid = amount != null && amount >= 0
    val categoryValid = !pickCategory || selectedCategory != null

    val availableCategories = remember(excludeCategories) {
        TransactionCategory.entries.filter {
            it !in excludeCategories && it != TransactionCategory.SALARY && it != TransactionCategory.TRANSFER
        }
    }

    IosSheet(
        title = title,
        onDismiss = onDismiss,
        saveEnabled = amountValid && categoryValid,
        onSave = save@{ close ->
            // 先把要保存的内容定下来，再让面板滑下去
            val category = selectedCategory
            val yuan = amount ?: 0.0
            close {
                // 面板滑下去之后再响这一声，听感上是「存好了」
                UiSound.play(context, UiSound.Kind.SAVE)
                onConfirm(category, yuan)
            }
        },
    ) { _ ->
        IosAmountField(
            value = amountText,
            onValueChange = { amountText = it },
            modifier = Modifier.padding(top = 10.dp),
        )

        if (pickCategory) {
            Text(
                text = "分类",
                style = IosText.caption,
                color = IosColor.secondaryLabel,
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
            )
            TransactionCategoryPillGrid(
                selected = selectedCategory,
                options = availableCategories,
                onSelect = { selectedCategory = it },
            )
        }
    }
}
