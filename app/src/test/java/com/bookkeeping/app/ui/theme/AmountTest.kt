package com.bookkeeping.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountTest {
    @Test fun inputPreservesCentsOrRejectsAmbiguousValues() {
        assertEquals("", editableYuan(""))
        assertEquals("0.", editableYuan("0."))
        assertEquals("12.30", editableYuan("12，30"))
        assertEquals("12.30", editableYuan("12.30"))
        listOf("-2", "1.2.3", "0.003", "1,234", "1234567890123").forEach { assertNull(editableYuan(it)) }
    }

    @Test fun amountsUseExactCentsEvenForLargeBalances() {
        assertEquals("¥0.01", yuan(1L))
        assertEquals("−¥1,234.50", yuan(-123450L))
        assertEquals("¥9,999,999,999.99", yuan(999999999999L))
    }

    @Test fun bothExpenseAmountsUseOneSizeRegardlessOfOrder() {
        val month = yuan(456789)
        val today = yuan(3210)
        assertEquals("¥4,567.89", month)
        assertEquals("¥32.10", today)
        val forward = expenseLayout(460, 16) { size -> month.length * size to today.length * size }
        val reverse = expenseLayout(460, 16) { size -> today.length * size to month.length * size }
        assertEquals(ExpenseLayout(26, false), forward)
        assertEquals(forward, reverse)
        assertEquals(ExpenseLayout(26, false), expenseLayout(800, 16) { 9 * it to 6 * it })
    }

    @Test fun longNumbersStackInsteadOfClippingCents() {
        val layout = expenseLayout(285, 16) { 14 * it to 13 * it }
        assertEquals(ExpenseLayout(20, true), layout)
    }
}
