package com.andrex.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun CategoryBudgetsDialog(
    budgets: Map<String, Double>,
    spentThisMonth: Map<String, Double>,
    onSaveBudget: (String, Double) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCat by remember { mutableStateOf(CATEGORIES.first()) }
    var limitInput by remember(selectedCat, budgets) {
        val existing = budgets[selectedCat] ?: 0.0
        mutableStateOf(if (existing > 0.0) String.format(Locale.US, "%.2f", existing) else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category Monthly Caps") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Select a category to set or clear its monthly cap (₱):", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CATEGORIES.take(3).forEach { cat ->
                        FilterChip(selected = selectedCat == cat, onClick = { selectedCat = cat }, label = { Text(cat) }, modifier = Modifier.weight(1f))
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CATEGORIES.drop(3).forEach { cat ->
                        FilterChip(selected = selectedCat == cat, onClick = { selectedCat = cat }, label = { Text(cat) }, modifier = Modifier.weight(1f))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { raw -> if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) limitInput = raw },
                        label = { Text("$selectedCat limit (0 = Off)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onSaveBudget(selectedCat, limitInput.toDoubleOrNull() ?: 0.0) }) { Text("Save") }
                }
                HorizontalDivider()
                CATEGORIES.forEach { cat ->
                    val cap = budgets[cat] ?: 0.0
                    val spent = spentThisMonth[cat] ?: 0.0
                    if (cap > 0.0) {
                        val ratio = (spent / cap).toFloat().coerceIn(0f, 1f)
                        val color = when {
                            spent > cap -> RedExpense
                            ratio >= 0.8f -> AmberWarning
                            else -> GreenPositive
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(cat, fontWeight = FontWeight.Medium)
                                Text(String.format(Locale.US, "₱%,.2f / ₱%,.2f", spent, cap), color = color, style = MaterialTheme.typography.bodySmall)
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                color = color,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecurringBillsDialog(
    bills: List<RecurringBill>,
    onAddBill: (String, Double, String, RecurringFrequency) -> Unit,
    onToggleBill: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var titleInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var categoryInput by remember { mutableStateOf("Bills") }
    var freqInput by remember { mutableStateOf(RecurringFrequency.MONTHLY) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recurring Bills & Expenses") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { errorMsg = null; titleInput = it.take(MAX_TITLE_LENGTH) },
                    label = { Text("Bill Name (e.g. Wi-Fi, Rent)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { raw -> if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) { errorMsg = null; amountInput = raw } },
                    label = { Text("Amount (₱)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecurringFrequency.entries.forEach { freq ->
                        FilterChip(selected = freqInput == freq, onClick = { freqInput = freq }, label = { Text(freq.label) }, modifier = Modifier.weight(1f))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CATEGORIES.forEach { cat ->
                        FilterChip(selected = categoryInput == cat, onClick = { categoryInput = cat }, label = { Text(cat) })
                    }
                }
                if (errorMsg != null) Text(errorMsg!!, color = RedExpense, style = MaterialTheme.typography.labelSmall)
                Button(
                    onClick = {
                        val amt = amountInput.toDoubleOrNull()
                        when {
                            titleInput.trim().isEmpty() -> errorMsg = "Enter a bill name."
                            amt == null || amt <= 0.0 -> errorMsg = "Enter a valid amount."
                            else -> {
                                onAddBill(titleInput.trim(), amt, categoryInput, freqInput)
                                titleInput = ""
                                amountInput = ""
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Add Recurring Bill") }

                HorizontalDivider()
                if (bills.isEmpty()) {
                    Text("No recurring bills yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    bills.forEach { bill ->
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bill.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${bill.frequency.label} • ₱${String.format(Locale.US, "%,.2f", bill.amount)} • Next: ${formatEpochDay(bill.nextDueEpochDay)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Switch(checked = bill.enabled, onCheckedChange = { onToggleBill(bill, it) })
                                IconButton(onClick = { onDeleteBill(bill.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Bill", tint = RedExpense)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
