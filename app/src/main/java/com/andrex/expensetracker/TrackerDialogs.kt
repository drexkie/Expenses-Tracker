package com.andrex.expensetracker

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Calendar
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
                    Checkbox(checked = rememberKeyword, onCheckedChange = { rememberKeyword = it })
                    Text("Remember \"$title\" for next time", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelectCategory(selectedCategory, rememberKeyword) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditExpenseDialog(
    entry: ExpenseLog,
    onDismiss: () -> Unit,
    onSaveEdit: (String, Double, String, Long) -> Unit,
    onDeleteEntry: () -> Unit
) {
    val context = LocalContext.current
    var titleInput by remember(entry.id) { mutableStateOf(entry.title) }
    var amountInput by remember(entry.id) { mutableStateOf(String.format(Locale.US, "%.2f", entry.amount)) }
    var categoryInput by remember(entry.id) { mutableStateOf(entry.category) }
    var timestampInput by remember(entry.id) { mutableLongStateOf(entry.timestamp) }
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }
    var errorMsg by remember(entry.id) { mutableStateOf<String?>(null) }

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
                    onValueChange = { errorMsg = null; titleInput = it.take(MAX_TITLE_LENGTH) },
                    label = { Text(if (entry.isIncome) "Source / Note" else "Item") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            errorMsg = null
                            amountInput = raw
                        }
                    },
                    label = { Text("Amount (₱)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = timestampInput }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(Calendar.YEAR, y)
                                cal.set(Calendar.MONTH, m)
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                timestampInput = cal.timeInMillis
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Date: ${formatDate(timestampInput)}")
                }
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
                if (errorMsg != null) {
                    Text(errorMsg!!, color = RedExpense, style = MaterialTheme.typography.labelSmall)
                }
                if (!confirmDelete) {
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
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
                    val parsedAmount = amountInput.toDoubleOrNull()
                    when {
                        cleanTitle.isEmpty() -> errorMsg = "Title cannot be empty."
                        parsedAmount == null || parsedAmount <= 0.0 -> errorMsg = "Enter an amount greater than 0."
                        parsedAmount > MAX_AMOUNT_VALUE -> errorMsg = "Amount is too large."
                        else -> onSaveEdit(cleanTitle, parsedAmount, categoryInput, timestampInput)
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun AddCashDialog(
    onDismiss: () -> Unit,
    onAddCash: (String, Double, Long) -> Unit
) {
    val context = LocalContext.current
    var labelInput by remember { mutableStateOf("") }
    var cashInput by remember { mutableStateOf("") }
    var timestampInput by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Cash (₱)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it.take(MAX_TITLE_LENGTH) },
                    label = { Text("Source / Note (e.g. Salary)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = cashInput,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            errorMsg = null
                            cashInput = raw
                        }
                    },
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance().apply { timeInMillis = timestampInput }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(Calendar.YEAR, y)
                                cal.set(Calendar.MONTH, m)
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                timestampInput = cal.timeInMillis
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Date: ${formatDate(timestampInput)}")
                }
                if (errorMsg != null) {
                    Text(errorMsg!!, color = RedExpense, style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val amt = cashInput.toDoubleOrNull()
                    val label = labelInput.trim().ifEmpty { "Cash Added" }
                    when {
                        amt == null || amt <= 0.0 -> errorMsg = "Enter an amount greater than 0."
                        amt > MAX_AMOUNT_VALUE -> errorMsg = "Amount is too large."
                        else -> onAddCash(label, amt, timestampInput)
                    }
                }
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun WhatsNewDialog(versionTag: String, notes: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What's New in $versionTag") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(notes, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got It") } }
    )
}

@Composable
internal fun TutorialDialog(versionTag: String, onFinish: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val steps = listOf(
        "1. Add Cash & Expenses" to "Tap '+ Cash' at the top right to add funds, or enter an item name and ₱ amount to log expenses.",
        "2. Search, Filter & Budgets" to "Search by item, pick any month, set a monthly budget in Settings, or tap the chart icon for summaries.",
        "3. Backup & Updates ($versionTag)" to "Back up or restore JSON files, export CSV for Excel, and install verified updates right inside Settings."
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
        dismissButton = { TextButton(onClick = onFinish) { Text("Skip") } }
    )
}
