package com.andrex.expensetracker

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private data class TutorialStep(val title: String, val description: String)

private val TUTORIAL_STEPS = listOf(
    TutorialStep(
        title = "1. Track Your Balance & Cash In",
        description = "Tap '+ Cash' in the top bar anytime you receive allowance, salary, or extra money. Your Current Balance updates immediately and highlights in green or red."
    ),
    TutorialStep(
        title = "2. Fast Auto-Categorized Expenses",
        description = "Type what you bought (like 'Jollibee' or 'Jeep') and the amount in ₱, then tap '+'. Common items auto-sort into categories, and new items let you save a custom rule."
    ),
    TutorialStep(
        title = "3. Filter Logs by Date (No Scrolling!)",
        description = "Open Settings (gear icon) and use 'Filter Logs by Date' to pick any calendar day. The main list instantly shows only what you bought on that exact date."
    ),
    TutorialStep(
        title = "4. Check What's New & GitHub Updates",
        description = "Every update shows a 'What's New?' summary and this walkthrough once. To install future versions, open Settings → Check for Updates to jump straight to GitHub Releases."
    )
)

@Composable
internal fun WhatsNewDialog(versionTag: String, notes: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("What's New?", fontWeight = FontWeight.Bold)
                Text("Update $versionTag", style = MaterialTheme.typography.labelMedium, color = Color(0xFF22C55E))
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(notes, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Got It") } }
    )
}

@Composable
internal fun TutorialDialog(versionTag: String, onFinish: () -> Unit) {
    var stepIndex by remember { mutableStateOf(0) }
    val currentStep = TUTORIAL_STEPS[stepIndex]
    val isLastStep = stepIndex == TUTORIAL_STEPS.lastIndex

    AlertDialog(
        onDismissRequest = onFinish,
        title = {
            Column {
                Text("How It Works ($versionTag)", fontWeight = FontWeight.Bold)
                Text("Step ${stepIndex + 1} of ${TUTORIAL_STEPS.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = (stepIndex + 1).toFloat() / TUTORIAL_STEPS.size.toFloat(), modifier = Modifier.fillMaxWidth())
                Text(currentStep.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(currentStep.description, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Button(onClick = { if (isLastStep) onFinish() else stepIndex += 1 }) {
                Text(if (isLastStep) "Start Using App" else "Next")
            }
        },
        dismissButton = {
            Row {
                if (stepIndex > 0) TextButton(onClick = { stepIndex -= 1 }) { Text("Back") }
                TextButton(onClick = onFinish) { Text("Skip") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryPickerDialog(title: String, amount: Double, onDismiss: () -> Unit, onSelectCategory: (String, Boolean) -> Unit) {
    var selectedCategory by remember { mutableStateOf(CATEGORIES.first()) }
    var rememberKeyword by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Couldn't auto-detect category for \"$title\" (₱${String.format(Locale.US, "%.2f", amount)}). Where should it go?", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CATEGORIES.forEach { cat ->
                        FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = rememberKeyword, onCheckedChange = { rememberKeyword = it })
                    Text("Remember \"$title\" for next time", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSelectCategory(selectedCategory, rememberKeyword) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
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
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = titleInput, onValueChange = { titleInput = it }, label = { Text(if (entry.isIncome) "Source / Note" else "Item") }, singleLine = true)
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { raw -> if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) amountInput = raw },
                    label = { Text("Amount (₱)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                if (!entry.isIncome) {
                    Text("Category", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CATEGORIES.forEach { cat ->
                            FilterChip(selected = categoryInput == cat, onClick = { categoryInput = cat }, label = { Text(cat) })
                        }
                    }
                }
                if (!confirmDelete) {
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Delete This Log", color = Color(0xFFEF4444))
                    }
                } else {
                    Button(onClick = onDeleteEntry, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)), modifier = Modifier.fillMaxWidth()) {
                        val actionLabel = if (entry.isIncome) "Deduct" else "Refund"
                        Text("Confirm Delete & $actionLabel ₱${String.format(Locale.US, "%.2f", entry.amount)}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanTitle = titleInput.trim()
                val parsedAmount = amountInput.toDoubleOrNull() ?: entry.amount
                if (cleanTitle.isNotEmpty() && parsedAmount > 0.0) onSaveEdit(cleanTitle, parsedAmount, categoryInput)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun AddCashDialog(onDismiss: () -> Unit, onAddCash: (String, Double) -> Unit) {
    var labelInput by remember { mutableStateOf("") }
    var cashInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Cash (₱)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = labelInput, onValueChange = { labelInput = it }, label = { Text("Source / Note (e.g. Salary)") }, singleLine = true)
                OutlinedTextField(
                    value = cashInput,
                    onValueChange = { raw -> if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) cashInput = raw },
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val amt = cashInput.toDoubleOrNull() ?: 0.0
                val label = labelInput.trim().ifEmpty { "Cash Added" }
                if (amt > 0.0) onAddCash(label, amt)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun SettingsDialog(
    isDarkMode: Boolean,
    dailyDeduction: Double,
    selectedDateKey: String?,
    expenses: List<ExpenseLog>,
    onToggleDarkMode: (Boolean) -> Unit,
    onSaveDailyDeduction: (Double) -> Unit,
    onSelectDateKey: (String?) -> Unit,
    onOpenTutorial: () -> Unit,
    onShowWhatsNew: () -> Unit,
    onExportLogs: () -> Unit,
    onCheckUpdate: ((UpdateResult) -> Unit) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var dailyInput by remember { mutableStateOf(if (dailyDeduction == 0.0) "" else String.format(Locale.US, "%.2f", dailyDeduction)) }
    var updateStatus by remember { mutableStateOf("") }
    var availableUpdate by remember { mutableStateOf<UpdateResult.Available?>(null) }
    var deleteConfirm by remember { mutableStateOf("") }

    fun openSystemDatePicker() {
        val cal = Calendar.getInstance()
        if (selectedDateKey != null) {
            runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(selectedDateKey) }?.getOrNull()?.let { cal.time = it }
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val picked = Calendar.getInstance().apply {
                    set(year, month, dayOfMonth, 0, 0, 0); set(Calendar.MILLISECOND, 0)
                }
                onSelectDateKey(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(picked.time))
                onDismiss()
            },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & App Info") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isDarkMode) "Theme: Dark Mode" else "Theme: Light Mode")
                    Switch(checked = isDarkMode, onCheckedChange = onToggleDarkMode)
                }

                HorizontalDivider()
                Text("Filter Logs by Date", fontWeight = FontWeight.SemiBold)
                Text(if (selectedDateKey != null) "Showing items on: ${formatDisplayDateKey(selectedDateKey)}" else "Showing: All Dates", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openSystemDatePicker() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (selectedDateKey != null) "Change Date" else "Pick Date")
                    }
                    if (selectedDateKey != null) TextButton(onClick = { onSelectDateKey(null) }) { Text("Show All") }
                }

                HorizontalDivider()
                Text("Daily Auto-Deduction (₱)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = dailyInput,
                        onValueChange = { raw -> if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) dailyInput = raw },
                        label = { Text("0.00 = Off") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onSaveDailyDeduction(dailyInput.toDoubleOrNull() ?: 0.0) }) { Text("Save") }
                }

                HorizontalDivider()
                Text("Guide & Release Notes", fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenTutorial, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tutorial")
                    }
                    OutlinedButton(onClick = onShowWhatsNew, modifier = Modifier.weight(1f)) { Text("What's New?") }
                }

                OutlinedButton(onClick = onExportLogs, modifier = Modifier.fillMaxWidth()) { Text("Export / Share Logs (${expenses.size})") }

                HorizontalDivider()
                Text("Installed Version: $APP_VERSION")
                OutlinedButton(
                    onClick = {
                        updateStatus = "Checking GitHub..."
                        availableUpdate = null
                        onCheckUpdate { result ->
                            when (result) {
                                is UpdateResult.UpToDate -> updateStatus = "Up to date ($VERSION_TAG)"
                                is UpdateResult.Error -> updateStatus = result.message
                                is UpdateResult.Available -> {
                                    updateStatus = "New version ${result.tag} is available on GitHub!"
                                    availableUpdate = result
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Check for Updates") }
                if (updateStatus.isNotEmpty()) Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                availableUpdate?.let { update ->
                    Button(
                        onClick = {
                            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(update.releasePageUrl)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(browserIntent) }.onFailure {
                                updateStatus = "Could not open browser: ${it.message}"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open ${update.tag} on GitHub")
                    }
                }

                HorizontalDivider()
                Text("Reset All Data (type DELETE to unlock)", color = Color(0xFFEF4444))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = deleteConfirm, onValueChange = { deleteConfirm = it }, label = { Text("Type DELETE") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(enabled = deleteConfirm == "DELETE", onClick = onResetAll) { Text("Reset") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

