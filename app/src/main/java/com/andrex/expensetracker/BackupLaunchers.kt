package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

private val JSON_MIME_TYPES = arrayOf("application/json")
private val INITIAL_BACKUPS_URI: Uri = Uri.parse(
    "content://com.android.externalstorage.documents/document/primary%3ADownload%2FMoxieLedger"
)

private class OpenJsonInBackupsFolder : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).apply {
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, INITIAL_BACKUPS_URI)
        }
}

internal class BackupActions(
    val launchBackupJson: () -> Unit,
    val launchRestoreJson: () -> Unit,
    val launchExportCsv: () -> Unit
)

@Composable
internal fun rememberBackupActions(
    balance: Double,
    dailyDeduction: Double,
    monthlyBudget: Double,
    expenses: List<ExpenseLog>,
    customRules: Map<String, String>,
    onBackupParsed: (BackupPayload) -> Unit,
    onMessage: (String) -> Unit
): BackupActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curBalance by rememberUpdatedState(balance)
    val curDaily by rememberUpdatedState(dailyDeduction)
    val curBudget by rememberUpdatedState(monthlyBudget)
    val curExpenses by rememberUpdatedState(expenses)
    val curRules by rememberUpdatedState(customRules)
    val curOnParsed by rememberUpdatedState(onBackupParsed)
    val curOnMessage by rememberUpdatedState(onMessage)

    var showBackupPicker by remember { mutableStateOf(false) }
    var savedBackups by remember { mutableStateOf<List<SavedBackupEntry>>(emptyList()) }
    var pickerDarkMode by remember { mutableStateOf(true) }

    fun openAndParse(uri: Uri) {
        scope.launch {
            BackupRepository.readAndParseBackup(context, uri)
                .onSuccess { curOnParsed(it) }
                .onFailure { err -> curOnMessage(err.message ?: "Could not read backup file.") }
        }
    }

    val legacyBackupJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val payload = exportBackupJson(curBalance, curDaily, curBudget, curExpenses, curRules)
                val savedName = BackupRepository.writeToUri(context, uri, payload)
                BackupRepository.incrementExportCounter(context, KEY_BACKUP_JSON_COUNTER)
                BackupRepository.rememberBackupUri(context, uri)
                savedName
            }.onSuccess { savedName ->
                curOnMessage("Saved $savedName (${curExpenses.size} logs).")
            }.onFailure { err ->
                curOnMessage("Backup failed: ${err.message ?: "error"}")
            }
        }
    }

    val legacyExportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val csv = exportExpensesCsv(curExpenses)
                val savedName = BackupRepository.writeToUri(context, uri, csv)
                BackupRepository.incrementExportCounter(context, KEY_EXPORT_CSV_COUNTER)
                savedName
            }.onSuccess { savedName ->
                curOnMessage("Exported $savedName (${curExpenses.size} logs).")
            }.onFailure { err ->
                curOnMessage("CSV export failed: ${err.message ?: "error"}")
            }
        }
    }

    val restoreJsonLauncher = rememberLauncherForActivityResult(
        contract = OpenJsonInBackupsFolder()
    ) { uri ->
        if (uri != null) openAndParse(uri)
    }

    if (showBackupPicker) {
        BackupPickerDialog(
            darkMode = pickerDarkMode,
            savedBackups = savedBackups,
            onSelectEntry = { entry ->
                showBackupPicker = false
                openAndParse(entry.uri)
            },
            onBrowseJson = {
                showBackupPicker = false
                restoreJsonLauncher.launch(JSON_MIME_TYPES)
            },
            onDismiss = { showBackupPicker = false }
        )
    }

    return remember(legacyBackupJsonLauncher, restoreJsonLauncher, legacyExportCsvLauncher) {
        BackupActions(
            launchBackupJson = {
                val num = BackupRepository.formatExportNumber(
                    BackupRepository.nextExportNumber(context, KEY_BACKUP_JSON_COUNTER)
                )
                val fileName = "$num-Moxie-Ledger-Backup-${LocalDate.now()}.json"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    scope.launch {
                        runCatching {
                            val payload = exportBackupJson(curBalance, curDaily, curBudget, curExpenses, curRules)
                            val savedName = BackupRepository.saveToBackupsFolder(
                                context, fileName, "application/json", payload
                            )
                            BackupRepository.incrementExportCounter(context, KEY_BACKUP_JSON_COUNTER)
                            savedName
                        }.onSuccess { savedName ->
                            curOnMessage("Saved to $BACKUP_FOLDER_LABEL/$savedName (${curExpenses.size} logs).")
                        }.onFailure { err ->
                            curOnMessage("Backup failed: ${err.message ?: "error"}")
                        }
                    }
                } else {
                    legacyBackupJsonLauncher.launch(fileName)
                }
            },
            launchRestoreJson = {
                scope.launch {
                    pickerDarkMode = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_DARK_MODE, true)
                    savedBackups = BackupRepository.loadAllBackups(context)
                    showBackupPicker = true
                }
            },
            launchExportCsv = {
                val num = BackupRepository.formatExportNumber(
                    BackupRepository.nextExportNumber(context, KEY_EXPORT_CSV_COUNTER)
                )
                val fileName = "$num-Moxie-Ledger-CSV-${LocalDate.now()}.csv"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    scope.launch {
                        runCatching {
                            val csv = exportExpensesCsv(curExpenses)
                            val savedName = BackupRepository.saveToBackupsFolder(context, fileName, "text/csv", csv)
                            BackupRepository.incrementExportCounter(context, KEY_EXPORT_CSV_COUNTER)
                            savedName
                        }.onSuccess { savedName ->
                            curOnMessage("Exported to $BACKUP_FOLDER_LABEL/$savedName (${curExpenses.size} logs).")
                        }.onFailure { err ->
                            curOnMessage("CSV export failed: ${err.message ?: "error"}")
                        }
                    }
                } else {
                    legacyExportCsvLauncher.launch(fileName)
                }
            }
        )
    }
}

@Composable
private fun BackupPickerDialog(
    darkMode: Boolean,
    savedBackups: List<SavedBackupEntry>,
    onSelectEntry: (SavedBackupEntry) -> Unit,
    onBrowseJson: () -> Unit,
    onDismiss: () -> Unit
) {
    MaterialTheme(colorScheme = if (darkMode) darkColorScheme() else lightColorScheme()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Moxie Ledger Backups") },
            text = {
                if (savedBackups.isEmpty()) {
                    Text(
                        "No backups found yet in $BACKUP_FOLDER_LABEL.\n\n" +
                            "Tap Browse .json and open $BACKUP_FOLDER_LABEL to restore an earlier backup."
                    )
                } else {
                    Column(
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Folder: $BACKUP_FOLDER_LABEL",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        savedBackups.forEach { entry ->
                            OutlinedCard(onClick = { onSelectEntry(entry) }, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(entry.displayName, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = formatFileSize(entry.sizeBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onBrowseJson) { Text("Browse .json") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
        )
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 0L -> "Backup file"
    bytes < 1024L -> "$bytes B"
    else -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
}

internal fun shareExpenseLogs(context: Context, totalBalance: Double, expenses: List<ExpenseLog>) {
    val summary = expenses.joinToString("\n") {
        val sign = if (it.isIncome) "+₱" else "-₱"
        "${formatDate(it.timestamp)} | [${it.category}] ${it.title}: $sign${String.format(Locale.US, "%.2f", it.amount)}"
    }.ifEmpty { "No expense logs." }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "Balance: ₱${String.format(Locale.US, "%.2f", totalBalance)}\n\n$summary")
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share Logs")) }
}

@Composable
internal fun RestoreConfirmDialog(
    payload: BackupPayload,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore Backup?") },
        text = {
            Text(
                "This will replace your current data with ${payload.expenses.size} logs, " +
                    "balance ₱${String.format(Locale.US, "%,.2f", payload.balance)}, " +
                    "and ${payload.customRules.size} saved category rules."
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
