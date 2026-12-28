package com.bookkeeping.app.ui.screen.transactions

import com.bookkeeping.app.data.local.entity.TransactionCategory
import org.junit.Assert.*
import org.junit.Test

class EntryLayoutTest {
    @Test fun defaultExpenseHasThreeFullRowsWithOtherInLastRow() {
        val rows = categoryRows(expenseChoices(TransactionCategory.FOOD), 4)
        assertEquals(listOf(4, 4, 4), rows.map { it.size })
        assertEquals(TransactionCategory.OTHER, rows.last().last())
        assertTrue(rows.flatten().contains(TransactionCategory.SNACK_DRINK))
        assertFalse(rows.flatten().contains(TransactionCategory.SALARY))
        assertEquals(4, incomeChoices(TransactionCategory.SALARY).size)
    }

    @Test fun legacySelectionsAndNarrowLayoutsPreserveEveryOption() {
        for (category in TransactionCategory.entries) {
            assertTrue(category in expenseChoices(category))
            assertTrue(category in incomeChoices(category))
        }
        val all = incomeChoices(TransactionCategory.SALARY, true)
        assertEquals(TransactionCategory.entries.toSet(), all.toSet())
        for (cols in 2..4) {
            val rows = categoryRows(all, cols)
            assertEquals(all, rows.flatten())
            assertTrue(rows.maxOf { it.size } - rows.minOf { it.size } <= 1)
            if (cols >= 3) assertTrue(rows.all { it.size > 1 })
        }
    }
}
