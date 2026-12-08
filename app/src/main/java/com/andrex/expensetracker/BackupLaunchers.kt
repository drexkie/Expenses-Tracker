package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.Locale

private const val KEY_BACKUP_JSON_COUNTER = "backup_json_counter"
private const val KEY_EXPORT_CSV_COUNTER = "export_csv_counter"
private const val KEY_SAVED_BACKUP_URIS = "saved_backup_uris"
private const val MAX_TRACKED_BACKUPS = 30
private val JSON_MIME_TYPES = arrayOf("application/json")

private data class SavedBackupEntry(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

internal class BackupActions(
    val launchBackupJson: () -> Unit,
    val launchRestoreJson: () -> Unit,
    val launchExportCsv: () -> Unit
)

@Composable
internal fun rememberBackupActions(
    balance: Double,
    dailyDeduction: Double,
    expenses: List<ExpenseLog>,
    customRules: Map<String, String>,
    onBackupParsed: (BackupPayload) -> Unit,
    onMessage: (String) -> Unit
): BackupActions {
    val context = LocalContext.current
    val curBalance by rememberUpdatedState(balance)
    val curDaily by rememberUpdatedState(dailyDeduction)
    val curExpenses by rememberUpdatedState(expenses)
    val curRules by rememberUpdatedState(customRules)
    val curOnParsed by rememberUpdatedState(onBackupParsed)
    val curOnMessage by rememberUpdatedState(onMessage)

    var showBackupPicker by remember { mutableStateOf(false) }
    var savedBackups by remember { mutableStateOf<List<SavedBackupEntry>>(emptyList()) }
    var pickerDarkMode by remember { mutableStateOf(true) }

    fun readAndParseBackup(uri: Uri) {
        try {
            val fileName = queryDisplayName(context, uri)
            if (!fileName.isNullOrBlank() && !fileName.lowercase(Locale.US).endsWith(".json")) {
                curOnMessage("Not a Moxie Ledger backup. Select a .json backup file.")
                return
            }
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Unable to read selected file.")
            parseBackupJson(raw)
                .onSuccess {
                    if (!fileName.isNullOrBlank() && isMoxieBackupFileName(fileName)) {
                        rememberBackupUri(context, uri)
                    }
                    curOnParsed(it)
                }
                .onFailure {
                    curOnMessage("Not a Moxie Ledger backup file. Pick a .json file exported by this app.")
                }
        } catch (e: Exception) {
            curOnMessage("Restore failed: ${e.message ?: "error"}")
        }
    }

    val backupJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val payload = exportBackupJson(curBalance, curDaily, curExpenses, curRules)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(payload) }
                ?: error("Unable to open destination file.")
            incrementExportCounter(context, KEY_BACKUP_JSON_COUNTER)
            rememberBackupUri(context, uri)
            val savedName = queryDisplayName(context, uri) ?: "backup"
            curOnMessage("Saved $savedName (${curExpenses.size} logs).")
        } catch (e: Exception) {
            curOnMessage("Backup failed: ${e.message ?: "error"}")
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val csv = exportExpensesCsv(curExpenses)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(csv) }
                ?: error("Unable to open destination file.")
            incrementExportCounter(context, KEY_EXPORT_CSV_COUNTER)
            val savedName = queryDisplayName(context, uri) ?: "CSV"
            curOnMessage("Exported $savedName (${curExpenses.size} logs).")
        } catch (e: Exception) {
            curOnMessage("CSV export failed: ${e.message ?: "error"}")
        }
    }

    val restoreJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) readAndParseBackup(uri)
    }

    if (showBackupPicker) {
        MaterialTheme(colorScheme = if (pickerDarkMode) darkColorScheme() else lightColorScheme()) {
            AlertDialog(
                onDismissRequest = { showBackupPicker = false },
                title = { Text("Moxie Ledger Backups") },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        savedBackups.forEach { entry ->
                            OutlinedCard(
                                onClick = {
                                    showBackupPicker = false
                                    readAndParseBackup(entry.uri)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = entry.displayName,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatFileSize(entry.sizeBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showBackupPicker = false
                        restoreJsonLauncher.launch(JSON_MIME_TYPES)
                    }) {
                        Text("Browse .json")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showBackupPicker = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }

    return remember(backupJsonLauncher, restoreJsonLauncher, exportCsvLauncher) {
        BackupActions(
            launchBackupJson = {
                val num = formatExportNumber(nextExportNumber(context, KEY_BACKUP_JSON_COUNTER))
                backupJsonLauncher.launch("$num-Moxie-Ledger-Backup-${LocalDate.now()}.json")
            },
            launchRestoreJson = {
                val entries = loadSavedBackups(context)
                if (entries.isNotEmpty()) {
                    pickerDarkMode = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_DARK_MODE, true)
                    savedBackups = entries
                    showBackupPicker = true
                } else {
                    restoreJsonLauncher.launch(JSON_MIME_TYPES)
                }
            },
            launchExportCsv = {
                val num = formatExportNumber(nextExportNumber(context, KEY_EXPORT_CSV_COUNTER))
                exportCsvLauncher.launch("$num-Moxie-Ledger-CSV-${LocalDate.now()}.csv")
            }
        )
    }
}

private fun nextExportNumber(context: Context, key: String): Int =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(key, 0) + 1

private fun incrementExportCounter(context: Context, key: String) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
}

private fun formatExportNumber(num: Int): String = String.format(Locale.US, "%02d", num)

private fun isMoxieBackupFileName(name: String): Boolean {
    val lower = name.trim().lowercase(Locale.US)
    if (!lower.endsWith(".json")) return false
    return lower.contains("moxie-ledger") ||
        lower.contains("moxie_ledger") ||
        lower.contains("moxie ledger") ||
        lower.contains("expense-tracker")
}

private fun rememberBackupUri(context: Context, uri: Uri) {
    runCatching {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
    }
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val existing = prefs.getString(KEY_SAVED_BACKUP_URIS, "").orEmpty()
        .lineSequence()
        .filter { it.isNotBlank() }
        .toList()
    val updated = (listOf(uri.toString()) + existing)
        .distinct()
        .take(MAX_TRACKED_BACKUPS)
        .joinToString("\n")
    prefs.edit().putString(KEY_SAVED_BACKUP_URIS, updated).apply()
}

private fun loadSavedBackups(context: Context): List<SavedBackupEntry> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val rawUris = prefs.getString(KEY_SAVED_BACKUP_URIS, "").orEmpty()
        .lineSequence()
        .filter { it.isNotBlank() }
        .toList()
    val valid = rawUris.mapNotNull { queryBackupEntry(context, Uri.parse(it)) }
    if (valid.size != rawUris.size) {
        prefs.edit()
            .putString(KEY_SAVED_BACKUP_URIS, valid.joinToString("\n") { it.uri.toString() })
            .apply()
    }
    return valid
}

private fun queryBackupEntry(context: Context, uri: Uri): SavedBackupEntry? = runCatching {
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null
    )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
        if (name.isNotBlank() && isMoxieBackupFileName(name)) {
            SavedBackupEntry(uri = uri, displayName = name, sizeBytes = size)
        } else {
            null
        }
    }
}.getOrNull()

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx) else null
        }
}.getOrNull()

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
    context.startActivity(Intent.createChooser(intent, "Share Logs"))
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
                "This will replace your current data with ${payload.expenses.size} logs " +
                    "and balance ₱${String.format(Locale.US, "%,.2f", payload.balance)} " +
                    "(${payload.customRules.size} saved category rules)."
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
