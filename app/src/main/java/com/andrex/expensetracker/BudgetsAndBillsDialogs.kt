package com.andrex.expensetracker

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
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
    var errorMsg by remember(selectedCat) { mutableStateOf<String?>(null) }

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
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(AMOUNT_INPUT_REGEX)) {
                                errorMsg = null
                                limitInput = raw
                            }
                        },
                        label = { Text("$selectedCat limit (0 = Off)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val parsed = if (limitInput.isBlank()) 0.0 else limitInput.toDoubleOrNull()
                        when {
                            parsed == null -> errorMsg = "Enter a valid number."
                            parsed > MAX_AMOUNT_VALUE -> errorMsg = "Limit is too large."
                            else -> {
                                errorMsg = null
                                onSaveBudget(selectedCat, parsed)
                            }
                        }
                    }) { Text("Save") }
                }
                if (errorMsg != null) Text(errorMsg!!, color = RedExpense, style = MaterialTheme.typography.labelSmall)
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
    onAddBill: (String, Double, String, RecurringFrequency, Long) -> Unit,
    onUpdateBill: (RecurringBill) -> Unit,
    onToggleBill: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editingEnabled by remember { mutableStateOf(true) }
    var titleInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var categoryInput by remember { mutableStateOf("Bills") }
    var freqInput by remember { mutableStateOf(RecurringFrequency.MONTHLY) }
    var dueEpochDay by remember { mutableLongStateOf(advanceDueEpochDay(LocalDate.now().toEpochDay(), RecurringFrequency.MONTHLY)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun resetForm() {
        editingId = null
        editingEnabled = true
        titleInput = ""
        amountInput = ""
        categoryInput = "Bills"
        freqInput = RecurringFrequency.MONTHLY
        dueEpochDay = advanceDueEpochDay(LocalDate.now().toEpochDay(), RecurringFrequency.MONTHLY)
        errorMsg = null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recurring Bills & Expenses") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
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
                    onValueChange = { raw -> if (raw.isEmpty() || raw.matches(AMOUNT_INPUT_REGEX)) { errorMsg = null; amountInput = raw } },
                    label = { Text("Amount (₱)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecurringFrequency.entries.forEach { freq ->
                        FilterChip(
                            selected = freqInput == freq,
                            onClick = {
                                freqInput = freq
                                if (editingId == null) dueEpochDay = advanceDueEpochDay(LocalDate.now().toEpochDay(), freq)
                            },
                            label = { Text(freq.label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        val cur = LocalDate.ofEpochDay(dueEpochDay)
                        val zone = ZoneId.systemDefault()
                        val minMillis = LocalDate.now().minusYears(1).atStartOfDay(zone).toInstant().toEpochMilli()
                        val curMillis = cur.atStartOfDay(zone).toInstant().toEpochMilli()
                        DatePickerDialog(
                            context,
                            { _, y, m, d -> dueEpochDay = LocalDate.of(y, m + 1, d).toEpochDay() },
                            cur.year, cur.monthValue - 1, cur.dayOfMonth
                        ).apply {
                            datePicker.minDate = minOf(minMillis, curMillis)
                        }.show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Next Due Date: ${formatEpochDay(dueEpochDay)}") }
                if (dueEpochDay <= LocalDate.now().toEpochDay() && (editingId == null || editingEnabled)) {
                    Text(
                        "Due today or earlier — saving will log & deduct due bill(s) immediately.",
                        color = AmberWarning,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CATEGORIES.forEach { cat ->
                        FilterChip(selected = categoryInput == cat, onClick = { categoryInput = cat }, label = { Text(cat) })
                    }
                }
                if (errorMsg != null) Text(errorMsg!!, color = RedExpense, style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val amt = amountInput.toDoubleOrNull()
                            when {
                                titleInput.trim().isEmpty() -> errorMsg = "Enter a bill name."
                                amt == null || amt <= 0.0 -> errorMsg = "Enter a valid amount."
                                amt > MAX_AMOUNT_VALUE -> errorMsg = "Amount is too large."
                                else -> {
                                    val id = editingId
                                    if (id != null) {
                                        onUpdateBill(RecurringBill(id, titleInput.trim(), amt, categoryInput, freqInput, dueEpochDay, editingEnabled))
                                    } else {
                                        onAddBill(titleInput.trim(), amt, categoryInput, freqInput, dueEpochDay)
                                    }
                                    resetForm()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (editingId != null) "Save Bill" else "Add Recurring Bill") }
                    if (editingId != null) {
                        OutlinedButton(onClick = { resetForm() }) { Text("Cancel") }
                    }
                }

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
                                    Text("${bill.title} [${bill.category}]", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${bill.frequency.label} • ₱${String.format(Locale.US, "%,.2f", bill.amount)} • Next: ${formatEpochDay(bill.nextDueEpochDay)}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingId = bill.id
                                        editingEnabled = bill.enabled
                                        titleInput = bill.title
                                        amountInput = String.format(Locale.US, "%.2f", bill.amount)
                                        categoryInput = bill.category
                                        freqInput = bill.frequency
                                        dueEpochDay = bill.nextDueEpochDay
                                        errorMsg = null
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Default.Edit, contentDescription = "Edit Bill") }
                                Switch(checked = bill.enabled, onCheckedChange = { onToggleBill(bill, it) })
                                IconButton(onClick = { if (editingId == bill.id) resetForm(); onDeleteBill(bill.id) }, modifier = Modifier.size(32.dp)) {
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
