package com.andrex.expensetracker

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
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
                        Text("Delete Entry", color = Color(0xFFEF4444))
                    }
                } else {
                    Button(
                        onClick = onDeleteEntry,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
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
    val scope = rememberCoroutineScope()
    var dailyInput by remember {
        mutableStateOf(if (dailyDeduction == 0.0) "" else String.format(Locale.US, "%.2f", dailyDeduction))
    }
    var updateStatus by remember { mutableStateOf("") }
    var availableUpdate by remember { mutableStateOf<UpdateResult.Available?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var deleteConfirm by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        title = { Text("Settings & App Info") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (isDarkMode) "Theme: Dark Mode" else "Theme: Light Mode")
                    Switch(checked = isDarkMode, onCheckedChange = onToggleDarkMode)
                }

                Text("Daily Auto-Deduction (₱)")
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = dailyInput,
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                dailyInput = raw
                            }
                        },
                        label = { Text("0.00 = Off") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onSaveDailyDeduction(dailyInput.toDoubleOrNull() ?: 0.0) }) {
                        Text("Save")
                    }
                }

                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance()
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                onSelectDateKey(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d))
                                onDismiss()
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedDateKey?.let { "Filter Date: ${formatDisplayDateKey(it)}" } ?: "Filter Logs by Date")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenTutorial, modifier = Modifier.weight(1f)) {
                        Text("Tutorial")
                    }
                    OutlinedButton(onClick = onShowWhatsNew, modifier = Modifier.weight(1f)) {
                        Text("What's New")
                    }
                }

                OutlinedButton(onClick = onExportLogs, modifier = Modifier.fillMaxWidth()) {
                    Text("Export / Share Logs (${expenses.size})")
                }

                HorizontalDivider()
                Text("Installed Version: $APP_VERSION")
                OutlinedButton(
                    enabled = !isChecking && !isDownloading,
                    onClick = {
                        isChecking = true
                        updateStatus = "Checking for updates..."
                        availableUpdate = null
                        onCheckUpdate { result ->
                            isChecking = false
                            when (result) {
                                is UpdateResult.UpToDate -> updateStatus = "Up to date ($VERSION_TAG)"
                                is UpdateResult.Error -> updateStatus = result.message
                                is UpdateResult.Available -> {
                                    updateStatus = "New version ${result.tag} ready!"
                                    availableUpdate = result
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isChecking) "Checking..." else "Check for Updates")
                }

                if (updateStatus.isNotEmpty()) {
                    Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                }

                if (isDownloading) {
                    val pct = downloadProgress
                    if (pct != null) {
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Downloading update... ${(pct * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Downloading update...",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                availableUpdate?.let { update ->
                    Button(
                        enabled = !isDownloading,
                        onClick = {
                            if (!UpdateManager.canInstallPackages(context)) {
                                updateStatus = "Please allow 'Install unknown apps' for Expense Tracker, then tap Download & Install again."
                                UpdateManager.openInstallPermissionSettings(context)
                                return@Button
                            }
                            isDownloading = true
                            downloadProgress = 0f
                            updateStatus = "Downloading ${update.tag}..."
                            scope.launch {
                                val res = UpdateManager.downloadAndInstallApk(
                                    context = context,
                                    apkUrl = update.releaseUrl,
                                    onProgress = { p ->
                                        downloadProgress = if (p < 0f) null else p
                                    }
                                )
                                isDownloading = false
                                res.onSuccess {
                                    updateStatus = "Opening installer for ${update.tag}..."
                                }.onFailure { err ->
                                    updateStatus = err.message ?: "Download failed."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isDownloading) "Downloading..." else "Download & Install ${update.tag}")
                    }
                    TextButton(
                        enabled = !isDownloading,
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl))
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Download in Browser Instead")
                    }
                }

                HorizontalDivider()
                Text("Reset All Data (type DELETE to unlock)", color = Color(0xFFEF4444))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = deleteConfirm,
                        onValueChange = { deleteConfirm = it },
                        label = { Text("Type DELETE") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = deleteConfirm == "DELETE" && !isDownloading,
                        onClick = onResetAll
                    ) {
                        Text("Reset")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !isDownloading, onClick = onDismiss) { Text("Close") }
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
        "2. Edit & Delete Entries" to "Tap the pencil icon on any row to edit details or delete an entry and automatically restore your balance.",
        "3. Filter & Updates ($versionTag)" to "Filter logs by category chips, pick any exact date in Settings, or update directly inside the app."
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
