package com.andrex.expensetracker

import java.util.UUID

enum class TransactionType {
    ADD, EXPENSE
}

data class ExpenseEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amount: Double,
    val type: TransactionType,
    val timestamp: Long = System.currentTimeMillis()
)
