package com.andrex.expensetracker

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Calendar
import java.util.Locale

@Composable
internal fun SettingsDialog(
    isDarkMode: Boolean,
    dailyDeduction: Double,
    monthlyBudget: Double,
    customRulesCount: Int,
    selectedDateKey: String?,
    expenses: List<ExpenseLog>,
    onToggleDarkMode: (Boolean) -> Unit,
    onSaveDailyDeduction: (Double) -> Unit,
    onSaveMonthlyBudget: (Double) -> Unit,
    onOpenCustomRules: () -> Unit,
    onSelectDateKey: (String?) -> Unit,
    onOpenTutorial: () -> Unit,
    onShowWhatsNew: () -> Unit,
    onBackupJson: () -> Unit,
    onRestoreJson: () -> Unit,
    onExportCsv: () -> Unit,
    onShareLogs: () -> Unit,
    onCheckUpdate: ((UpdateResult) -> Unit) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dailyInput by remember {
        mutableStateOf(if (dailyDeduction == 0.0) "" else String.format(Locale.US, "%.2f", dailyDeduction))
    }
    var budgetInput by remember {
        mutableStateOf(if (monthlyBudget == 0.0) "" else String.format(Locale.US, "%.2f", monthlyBudget))
    }
    var updateStatus by remember { mutableStateOf("") }
    var availableUpdate by remember { mutableStateOf<UpdateResult.Available?>(null) }
    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var showSupportDialog by remember { mutableStateOf(false) }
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

                Text("Monthly Spending Budget (₱)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = budgetInput,
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) budgetInput = raw
                        },
                        label = { Text("0.00 = Off") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        onSaveMonthlyBudget(budgetInput.toDoubleOrNull() ?: 0.0)
                        Toast.makeText(context, "Monthly budget saved.", Toast.LENGTH_SHORT).show()
                    }) { Text("Save") }
                }

                Text("Daily Auto-Deduction (₱)")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = dailyInput,
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) dailyInput = raw
                        },
                        label = { Text("0.00 = Off") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        onSaveDailyDeduction(dailyInput.toDoubleOrNull() ?: 0.0)
                        Toast.makeText(context, "Daily deduction saved.", Toast.LENGTH_SHORT).show()
                    }) { Text("Save") }
                }

                OutlinedButton(onClick = onOpenCustomRules, modifier = Modifier.fillMaxWidth()) {
                    Text("Manage Saved Keywords ($customRulesCount)")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance()
                            selectedDateKey?.let { key ->
                                runCatching { LocalDate.parse(key) }.getOrNull()?.let { d ->
                                    cal.set(d.year, d.monthValue - 1, d.dayOfMonth)
                                }
                            }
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
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(selectedDateKey?.let { "Date: ${formatDisplayDateKey(it)}" } ?: "Filter by Exact Date")
                    }
                    if (selectedDateKey != null) {
                        TextButton(onClick = { onSelectDateKey(null) }) { Text("Clear") }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenTutorial, modifier = Modifier.weight(1f)) { Text("Tutorial") }
                    OutlinedButton(onClick = onShowWhatsNew, modifier = Modifier.weight(1f)) { Text("What's New") }
                }

                HorizontalDivider()
                Text("Backup & Export (${expenses.size} logs)", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onBackupJson, modifier = Modifier.weight(1f)) { Text("Backup JSON") }
                    OutlinedButton(onClick = onRestoreJson, modifier = Modifier.weight(1f)) { Text("Restore JSON") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExportCsv, modifier = Modifier.weight(1f)) { Text("Export CSV") }
                    OutlinedButton(onClick = onShareLogs, modifier = Modifier.weight(1f)) { Text("Share Text") }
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
                ) { Text(if (isChecking) "Checking..." else "Check for Updates") }

                if (updateStatus.isNotEmpty()) Text(updateStatus, style = MaterialTheme.typography.bodySmall)

                if (isDownloading) {
                    val pct = downloadProgress
                    if (pct != null) {
                        LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                        Text("Downloading update... ${(pct * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Downloading update...", style = MaterialTheme.typography.labelSmall)
                    }
                }

                availableUpdate?.let { update ->
                    Button(
                        enabled = !isDownloading,
                        onClick = {
                            if (!UpdateManager.canInstallPackages(context)) {
                                updateStatus = "Please allow 'Install unknown apps' for Moxie Ledger, then tap Download & Install again."
                                UpdateManager.openInstallPermissionSettings(context)
                                return@Button
                            }
                            isDownloading = true
                            downloadProgress = 0f
                            updateStatus = "Downloading ${update.tag}..."
                            scope.launch {
                                val res = UpdateManager.downloadAndInstallApk(
                                    context = context,
                                    apkUrl = update.apkUrl,
                                    onProgress = { p -> downloadProgress = if (p < 0f) null else p }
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
                    ) { Text(if (isDownloading) "Downloading..." else "Download & Install ${update.tag}") }

                    TextButton(
                        enabled = !isDownloading,
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_RELEASES_URL)))
                            }.onFailure {
                                Toast.makeText(context, "Could not open browser.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open Releases Page in Browser") }
                }

                HorizontalDivider()
                Text("Support Development", fontWeight = FontWeight.SemiBold)
                Text("Optional tips help support the Google Play Store release.", style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(
                    enabled = !isDownloading,
                    onClick = { showSupportDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Donate / Support App") }

                HorizontalDivider()
                Text("Reset All Data (type DELETE to unlock)", color = RedExpense)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = deleteConfirm,
                        onValueChange = { deleteConfirm = it },
                        label = { Text("Type DELETE") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(enabled = deleteConfirm == "DELETE" && !isDownloading, onClick = onResetAll) {
                        Text("Reset")
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !isDownloading, onClick = onDismiss) { Text("Close") } }
    )

    if (showSupportDialog) SupportDialog(onDismiss = { showSupportDialog = false })
}
