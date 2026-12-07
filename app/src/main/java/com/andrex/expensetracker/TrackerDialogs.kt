package com.andrex.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryPickerDialog(
    title: String,
    amount: Double,
    onDismiss: () -> Unit,
    onSelectCategory: (String, Boolean) -> Unit
) {
    var selectedCategory by remember { mutableStateOf(CATEGORIES.first()) }
    var rememberKeyword by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "New item: \"$title\" (₱${String.format(Locale.US, "%.2f", amount)}). Where should it go?",
                    style = MaterialTheme.typography.bodyMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = rememberKeyword,
                        onCheckedChange = { rememberKeyword = it }
                    )
                    Text("Remember \"$title\" for next time", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelectCategory(selectedCategory, rememberKeyword) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditExpenseDialog(
    entry: ExpenseLog,
    onDismiss: () -> Unit,
    onSaveEdit: (String, Double, String) -> Unit,
    onDeleteEntry: () -> Unit
) {
    var titleInput by remember(entry.id) { mutableStateOf(entry.title) }
    var amountInput by remember(entry.id) { mutableStateOf(String.format(Locale.US, "%.2f", entry.amount)) }
    var categoryInput by remember(entry.id) { mutableStateOf(entry.category) }
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry.isIncome) "Edit Cash Entry" else "Edit Expense") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text(if (entry.isIncome) "Source / Note" else "Item") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            amountInput = raw
                        }
                    },
                    label = { Text("Amount (₱)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                if (!entry.isIncome) {
                    Text("Category", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = categoryInput == cat,
                                onClick = { categoryInput = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                }
                if (!confirmDelete) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete Entry", color = RedExpense)
                    }
                } else {
                    Button(
                        onClick = onDeleteEntry,
                        colors = ButtonDefaults.buttonColors(containerColor = RedExpense),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val actionLabel = if (entry.isIncome) "Deduct" else "Refund"
                        Text("Confirm Delete & $actionLabel ₱${String.format(Locale.US, "%.2f", entry.amount)}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanTitle = titleInput.trim()
                    val parsedAmount = amountInput.toDoubleOrNull() ?: entry.amount
                    if (cleanTitle.isNotEmpty() && parsedAmount > 0.0) {
                        onSaveEdit(cleanTitle, parsedAmount, categoryInput)
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun AddCashDialog(
    onDismiss: () -> Unit,
    onAddCash: (String, Double) -> Unit
) {
    var labelInput by remember { mutableStateOf("") }
    var cashInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Cash (₱)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    label = { Text("Source / Note (e.g. Salary)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = cashInput,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            cashInput = raw
                        }
                    },
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val amt = cashInput.toDoubleOrNull() ?: 0.0
                    val label = labelInput.trim().ifEmpty { "Cash Added" }
                    if (amt > 0.0) onAddCash(label, amt)
                }
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun WhatsNewDialog(
    versionTag: String,
    notes: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's New in $versionTag") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(notes, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Got It") }
        }
    )
}

@Composable
internal fun TutorialDialog(
    versionTag: String,
    onFinish: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    val steps = listOf(
        "1. Add Cash & Expenses" to "Tap '+ Cash' at the top right to add funds, or enter an item name and ₱ amount to log expenses.",
        "2. Search, Filter & Charts" to "Search by item name, pick any month, filter by category chips, or tap the chart icon for Donut & Bar summaries.",
        "3. Backup & Updates ($versionTag)" to "Back up or restore JSON files, export CSV for Excel, and install app updates right inside Settings."
    )
    AlertDialog(
        onDismissRequest = onFinish,
        title = { Text(steps[step].first) },
        text = { Text(steps[step].second, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = { if (step < steps.lastIndex) step++ else onFinish() }) {
                Text(if (step < steps.lastIndex) "Next" else "Finish")
            }
        },
        dismissButton = {
            TextButton(onClick = onFinish) { Text("Skip") }
        }
    )
}
