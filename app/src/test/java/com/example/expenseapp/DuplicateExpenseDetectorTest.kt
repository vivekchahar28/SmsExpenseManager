package com.example.expenseapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateExpenseDetectorTest {

    @Test
    fun marksSimilarTransactionsWithinOneToFiveDays() {
        val a = Expense(
            id = "a1",
            amount = 499.0,
            date = "2026-04-10",
            source = "Amazon",
            ruleCategory = "Shopping",
            aiCategory = "Shopping",
            paymentType = "Credit Card",
            raw = "Your card will be billed Rs 499 for Amazon order."
        )
        val b = Expense(
            id = "b1",
            amount = 500.0,
            date = "2026-04-13",
            source = "Amazon",
            ruleCategory = "Shopping",
            aiCategory = "Shopping",
            paymentType = "Credit Card",
            raw = "Rs 500 debited for Amazon order on your card."
        )

        val ids = DuplicateExpenseDetector.duplicateReviewIds(listOf(a, b))
        assertTrue(ids.contains("a1"))
        assertTrue(ids.contains("b1"))
    }

    @Test
    fun doesNotMarkSameDayTransactions() {
        val a = Expense(
            id = "a2",
            amount = 100.0,
            date = "2026-04-10",
            source = "Store",
            ruleCategory = "Shopping",
            aiCategory = "Shopping",
            paymentType = "UPI",
            raw = "Will be billed Rs 100 for order."
        )
        val b = Expense(
            id = "b2",
            amount = 100.0,
            date = "2026-04-10",
            source = "Store",
            ruleCategory = "Shopping",
            aiCategory = "Shopping",
            paymentType = "UPI",
            raw = "Rs 100 debited for order."
        )

        val ids = DuplicateExpenseDetector.duplicateReviewIds(listOf(a, b))
        assertFalse(ids.contains("a2"))
        assertFalse(ids.contains("b2"))
    }
}
