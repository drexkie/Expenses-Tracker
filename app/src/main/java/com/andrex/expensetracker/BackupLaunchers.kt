package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import java.util.Locale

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

    val backupJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val payload = exportBackupJson(curBalance, curDaily, curExpenses, curRules)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(payload) }
                ?: error("Unable to open destination file.")
            curOnMessage("Backup saved (${curExpenses.size} logs).")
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
            curOnMessage("CSV exported (${curExpenses.size} logs).")
        } catch (e: Exception) {
            curOnMessage("CSV export failed: ${e.message ?: "error"}")
        }
    }

    val restoreJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Unable to read selected file.")
            parseBackupJson(raw)
                .onSuccess { curOnParsed(it) }
                .onFailure { curOnMessage(it.message ?: "Invalid backup file.") }
        } catch (e: Exception) {
            curOnMessage("Restore failed: ${e.message ?: "error"}")
        }
    }

    return remember(backupJsonLauncher, restoreJsonLauncher, exportCsvLauncher) {
        BackupActions(
            launchBackupJson = { backupJsonLauncher.launch("moxie-ledger-backup-${LocalDate.now()}.json") },
            launchRestoreJson = { restoreJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
            launchBackupJson = { backupJsonLauncher.launch("moxie-ledger-backup-${LocalDate.now()}.json") },
        )
    }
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
