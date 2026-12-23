package com.andrex.expensetracker

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
    onAddBill: (String, Double, String, RecurringFrequency, Long, Int, Boolean) -> Unit,
    onUpdateBill: (RecurringBill) -> Unit,
    onToggleBill: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editingEnabled by remember { mutableStateOf(true) }
    var editingCompleted by remember { mutableStateOf(false) }
    var editingPaidCount by remember { mutableIntStateOf(0) }
    var editingOriginalDue by remember { mutableLongStateOf(0L) }
    var editingAnchorDay by remember { mutableLongStateOf(0L) }
    var titleInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var durationInput by remember { mutableStateOf("") }
    var autoListMonthly by remember { mutableStateOf(true) }
    var categoryInput by remember { mutableStateOf("Bills") }
    var freqInput by remember { mutableStateOf(RecurringFrequency.MONTHLY) }
    var dueEpochDay by remember { mutableLongStateOf(advanceDueEpochDay(LocalDate.now().toEpochDay(), RecurringFrequency.MONTHLY)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun resetForm() {
        editingId = null
        editingEnabled = true
        editingCompleted = false
        editingPaidCount = 0
        editingOriginalDue = 0L
        editingAnchorDay = 0L
        titleInput = ""
        amountInput = ""
        durationInput = ""
        autoListMonthly = true
        categoryInput = "Bills"
        freqInput = RecurringFrequency.MONTHLY
        dueEpochDay = advanceDueEpochDay(LocalDate.now().toEpochDay(), RecurringFrequency.MONTHLY)
        errorMsg = null
    }

    fun startEditing(bill: RecurringBill) {
        editingId = bill.id
        editingEnabled = bill.enabled
        editingCompleted = isBillCompleted(bill)
        editingPaidCount = bill.paidCount
        editingOriginalDue = bill.nextDueEpochDay
        editingAnchorDay = bill.anchorEpochDay
        titleInput = bill.title
        amountInput = String.format(Locale.US, "%.2f", bill.amount)
        durationInput = if (bill.durationMonths > 0) bill.durationMonths.toString() else ""
        autoListMonthly = bill.autoListMonthly
        categoryInput = bill.category
        freqInput = bill.frequency
        dueEpochDay = bill.nextDueEpochDay
        errorMsg = null
    }

    val activeBills = bills.filter { it.enabled && !isBillCompleted(it) }
    val pausedBills = bills.filter { !it.enabled && !isBillCompleted(it) }
    val completedBills = bills.filter { isBillCompleted(it) }
    val parsedDurationPreview = durationInput.toIntOrNull()?.coerceIn(0, MAX_BILL_DURATION_MONTHS) ?: 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recurring Bills & Expenses") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { errorMsg = null; titleInput = it.take(MAX_TITLE_LENGTH) },
                    label = { Text("Bill Name (e.g. Wi-Fi, Rent)") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { raw -> if (raw.isEmpty() || raw.matches(AMOUNT_INPUT_REGEX)) { errorMsg = null; amountInput = raw } },
                        label = { Text("Amount (₱)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = durationInput,
                        onValueChange = { raw -> if (raw.isEmpty() || raw.matches(DURATION_INPUT_REGEX)) { errorMsg = null; durationInput = raw } },
                        label = { Text("Months") },
                        placeholder = { Text("Ongoing") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.9f)
                    )
                }
                Text(
                    text = buildFormDurationPreview(freqInput, dueEpochDay, parsedDurationPreview),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        ).apply { datePicker.minDate = minOf(minMillis, curMillis) }.show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Next Due Date: ${formatEpochDay(dueEpochDay)}") }
                if (freqInput == RecurringFrequency.MONTHLY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Auto-list upcoming months", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text("Shows future monthly bills under Active Bills", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = autoListMonthly, onCheckedChange = { autoListMonthly = it })
                    }
                }
                if (dueEpochDay <= LocalDate.now().toEpochDay() && (editingId == null || (editingEnabled && !editingCompleted))) {
                    Text(
                        "Due today or earlier — saving will log due bill(s) and schedule the next one automatically.",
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
                            val parsedDur = if (durationInput.isBlank()) 0 else durationInput.toIntOrNull()
                            when {
                                titleInput.trim().isEmpty() -> errorMsg = "Enter a bill name."
                                amt == null || amt <= 0.0 -> errorMsg = "Enter a valid amount."
                                amt > MAX_AMOUNT_VALUE -> errorMsg = "Amount is too large."
                                parsedDur == null || parsedDur < 0 || parsedDur > MAX_BILL_DURATION_MONTHS ->
                                    errorMsg = "Enter 1–$MAX_BILL_DURATION_MONTHS months, or leave blank for ongoing."
                                editingId != null && freqInput == RecurringFrequency.MONTHLY && parsedDur in 1..editingPaidCount ->
                                    errorMsg = "Duration must exceed $editingPaidCount logged months (or leave blank)."
                                else -> {
                                    val id = editingId
                                    if (id != null) {
                                        val anchor = if (dueEpochDay != editingOriginalDue) dueEpochDay else resolvedAnchorDay(editingAnchorDay, dueEpochDay)
                                        val willBeCompleted = isBillCompleted(freqInput, anchor, dueEpochDay, parsedDur, editingPaidCount)
                                        val shouldEnable = when {
                                            willBeCompleted -> false
                                            editingCompleted -> true
                                            else -> editingEnabled
                                        }
                                        onUpdateBill(
                                            RecurringBill(id, titleInput.trim(), amt, categoryInput, freqInput, dueEpochDay, shouldEnable, parsedDur, editingPaidCount, autoListMonthly, anchor)
                                        )
                                    } else {
                                        onAddBill(titleInput.trim(), amt, categoryInput, freqInput, dueEpochDay, parsedDur, autoListMonthly)
                                    }
                                    resetForm()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (editingId != null) "Save Bill" else "Add Recurring Bill") }
                    if (editingId != null) OutlinedButton(onClick = { resetForm() }) { Text("Cancel") }
                }

                HorizontalDivider()
                if (bills.isEmpty()) {
                    Text("No recurring bills yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    if (activeBills.isNotEmpty()) {
                        Text("Active Bills (${activeBills.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        activeBills.forEach { bill ->
                            RecurringBillCard(bill, { startEditing(bill) }, { onToggleBill(bill, it) }) { if (editingId == bill.id) resetForm(); onDeleteBill(bill.id) }
                        }
                    }
                    if (pausedBills.isNotEmpty()) {
                        Text("Paused Bills (${pausedBills.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        pausedBills.forEach { bill ->
                            RecurringBillCard(bill, { startEditing(bill) }, { onToggleBill(bill, it) }) { if (editingId == bill.id) resetForm(); onDeleteBill(bill.id) }
                        }
                    }
                    if (completedBills.isNotEmpty()) {
                        Text("Completed Bills (${completedBills.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = GreenPositive)
                        completedBills.forEach { bill ->
                            RecurringBillCard(bill, { startEditing(bill) }, { onToggleBill(bill, it) }) { if (editingId == bill.id) resetForm(); onDeleteBill(bill.id) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
