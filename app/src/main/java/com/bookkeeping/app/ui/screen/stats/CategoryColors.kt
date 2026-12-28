package com.bookkeeping.app.ui.screen.stats

import androidx.compose.ui.graphics.Color
import com.bookkeeping.app.data.local.entity.TransactionCategory
import com.bookkeeping.app.ui.screen.transactions.categoryVisual

fun categoryColor(category: TransactionCategory): Color = categoryVisual(category).color
