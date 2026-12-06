package com.andrex.expensetracker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private const val PREFS_NAME = "expense_tracker_prefs"
private const val KEY_DAILY_DEDUCTION = "daily_deduction"
private const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DailyReviewWorker.schedule10PMReview(this)
        val storage = StorageManager(this)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        setContent {
            ExpenseTrackerApp(storage = storage, prefs = prefs)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseTrackerApp(
    storage: StorageManager,
    prefs: SharedPreferences
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installedVersion = "v${BuildConfig.VERSION_NAME}"

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    var isDarkMode by remember { mutableStateOf(storage.isDarkMode()) }
    var dailyDeduction by remember { mutableStateOf(readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0)) }
    var entries by remember { mutableStateOf(safeLoadEntries(storage)) }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val updated = applyDailyDeductionIfNeeded(prefs, storage, entries)
        entries = updated
    }

    val handMoney = storage.getHandMoney(entries)
    val todayNet = storage.getTodayNet(entries)
    val weekNet = storage.getWeekNet(entries)
    val monthNet = storage.getMonthNet(entries)

    var itemTitle by remember { mutableStateOf("") }
    var itemAmount by remember { mutableStateOf("") }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<ExpenseEntry?>(null) }

    val colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Expense Tracker", fontWeight = FontWeight.Bold)
                            Text(
                                text = "$installedVersion (Build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = { showCashDialog = true }) {
                            Text("+ Cash", color = Color(0xFF22C55E), fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BalanceSummaryCard(
                    handMoney = handMoney,
                    todayNet = todayNet,
                    weekNet = weekNet,
                    monthNet = monthNet
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = itemTitle,
                        onValueChange = { itemTitle = it },
                        label = { Text("Expense item") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f)
                    )
                    OutlinedTextField(
                        value = itemAmount,
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                itemAmount = raw
                            }
                        },
                        label = { Text("₱") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.9f)
                    )
                    FilledIconButton(
                        onClick = {
                            val parsed = itemAmount.toDoubleOrNull() ?: 0.0
                            val cleanTitle = itemTitle.trim()
                            if (cleanTitle.isNotEmpty() && parsed > 0.0) {
                                val newEntry = ExpenseEntry(
                                    title = cleanTitle,
                                    amount = -abs(parsed),
                                    type = TransactionType.EXPENSE
                                )
                                val updated = listOf(newEntry) + entries
                                entries = updated
                                storage.saveEntries(updated)
                                itemTitle = ""
                                itemAmount = ""
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Deduct Expense")
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = entries, key = { it.id }) { entry ->
                        TransactionRowCard(
                            entry = entry,
                            onEdit = { editingEntry = entry }
                        )
                    }
                }
            }
        }

        if (showCashDialog) {
            AddCashDialog(
                onDismiss = { showCashDialog = false },
                onAddCash = { title, added ->
                    val newEntry = ExpenseEntry(
                        title = title.ifBlank { "Cash Added" },
                        amount = abs(added),
                        type = TransactionType.ADD
                    )
                    val updated = listOf(newEntry) + entries
                    entries = updated
                    storage.saveEntries(updated)
                    showCashDialog = false
                }
            )
        }

        editingEntry?.let { target ->
            EditEntryDialog(
                entry = target,
                onDismiss = { editingEntry = null },
                onSaveEdit = { newTitle, newPositiveAmount ->
                    val signedAmount = if (target.type == TransactionType.ADD) {
                        abs(newPositiveAmount)
                    } else {
                        -abs(newPositiveAmount)
                    }
                    val updated = entries.map { current ->
                        if (current.id == target.id) {
                            current.copy(title = newTitle, amount = signedAmount)
                        } else {
                            current
                        }
                    }
                    entries = updated
                    storage.saveEntries(updated)
                    editingEntry = null
                },
                onDeleteEntry = {
                    val updated = entries.filterNot { it.id == target.id }
                    entries = updated
                    storage.saveEntries(updated)
                    editingEntry = null
                }
            )
        }

        if (showSettingsDialog) {
            SettingsDialog(
                installedVersion = installedVersion,
                isDarkMode = isDarkMode,
                dailyDeduction = dailyDeduction,
                entries = entries,
                onToggleDarkMode = { enabled ->
                    isDarkMode = enabled
                    storage.setDarkMode(enabled)
                },
                onSaveDailyDeduction = { newDaily ->
                    dailyDeduction = newDaily
                    prefs.edit().putLong(KEY_DAILY_DEDUCTION, newDaily.toBits()).apply()
                },
                onExportLogs = {
                    val summary = entries.joinToString("\n") { item ->
                        val sign = if (item.amount >= 0.0) "+" else "-"
                        "${formatDate(item.timestamp)} | ${item.title}: ${sign}₱${String.format(Locale.US, "%.2f", abs(item.amount))}"
                    }.ifEmpty { "No logs yet." }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Hand Money: ₱${String.format(Locale.US, "%.2f", handMoney)}\n\n$summary"
                        )
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Logs"))
                },
                onResetAll = {
                    storage.clearAllEntries()
                    entries = emptyList()
                    dailyDeduction = 0.0
                    prefs.edit()
                        .putLong(KEY_DAILY_DEDUCTION, 0.0.toBits())
                        .remove(KEY_LAST_DEDUCT_DAY)
                        .apply()
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}

@Composable
private fun BalanceSummaryCard(
    handMoney: Double,
    todayNet: Double,
    weekNet: Double,
    monthNet: Double
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Hand Money", style = MaterialTheme.typography.labelMedium)
            Text(
                text = String.format(Locale.US, "₱%,.2f", handMoney),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = if (handMoney >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
            )
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PeriodMetric("Today", todayNet)
                PeriodMetric("This Week", weekNet)
                PeriodMetric("This Month", monthNet)
            }
        }
    }
}

@Composable
private fun PeriodMetric(label: String, value: Double) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(
            text = String.format(Locale.US, "₱%,.2f", value),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (value >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
        )
    }
}

@Composable
private fun TransactionRowCard(
    entry: ExpenseEntry,
    onEdit: () -> Unit
) {
    val isIncome = entry.type == TransactionType.ADD || entry.amount >= 0.0
    val amountColor = if (isIncome) Color(0xFF22C55E) else Color(0xFFEF4444)
    val prefix = if (isIncome) "+" else "-"

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.title, fontWeight = FontWeight.SemiBold)
                Text(formatDate(entry.timestamp), style = MaterialTheme.typography.bodySmall)
            }
            Text(
                text = String.format(Locale.US, "%s₱%,.2f", prefix, abs(entry.amount)),
                fontWeight = FontWeight.Bold,
                color = amountColor,
                modifier = Modifier.padding(end = 8.dp)
            )
            IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Edit, contentDescription = "Edit")
            }
        }
    }
}



@Composable
private fun EditEntryDialog(
    entry: ExpenseEntry,
    onDismiss: () -> Unit,
    onSaveEdit: (String, Double) -> Unit,
    onDeleteEntry: () -> Unit
) {
    var titleInput by remember(entry.id) { mutableStateOf(entry.title) }
    var amountInput by remember(entry.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", abs(entry.amount)))
    }
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry.type == TransactionType.ADD) "Edit Cash Entry" else "Edit Expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Title") },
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
                if (!confirmDelete) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete This Entry", color = Color(0xFFEF4444))
                    }
                } else {
                    Button(
                        onClick = onDeleteEntry,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Confirm Delete (₱${String.format(Locale.US, "%.2f", abs(entry.amount))})")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanTitle = titleInput.trim()
                    val parsed = amountInput.toDoubleOrNull() ?: abs(entry.amount)
                    if (cleanTitle.isNotEmpty() && parsed > 0.0) {
                        onSaveEdit(cleanTitle, parsed)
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
private fun AddCashDialog(
    onDismiss: () -> Unit,
    onAddCash: (String, Double) -> Unit
) {
    var sourceInput by remember { mutableStateOf("Allowance / Cash") }
    var cashInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Cash (₱)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = sourceInput,
                    onValueChange = { sourceInput = it },
                    label = { Text("Note / Source") },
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
                    if (amt > 0.0) onAddCash(sourceInput.trim(), amt)
                }
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SettingsDialog(
    installedVersion: String,
    isDarkMode: Boolean,
    dailyDeduction: Double,
    entries: List<ExpenseEntry>,
    onToggleDarkMode: (Boolean) -> Unit,
    onSaveDailyDeduction: (Double) -> Unit,
    onExportLogs: () -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var dailyInput by remember {
        mutableStateOf(if (dailyDeduction == 0.0) "" else String.format(Locale.US, "%.2f", dailyDeduction))
    }
    var updateStatus by remember { mutableStateOf("") }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var deleteConfirm by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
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

                OutlinedButton(onClick = onExportLogs, modifier = Modifier.fillMaxWidth()) {
                    Text("Export / Share Logs (${entries.size})")
                }

                HorizontalDivider()
                Text("Installed Version: $installedVersion (Build ${BuildConfig.VERSION_CODE})")

                OutlinedButton(
                    enabled = !isDownloading,
                    onClick = {
                        updateStatus = "Checking GitHub releases..."
                        availableRelease = null
                        scope.launch {
                            val result = UpdateManager.checkForUpdate(installedVersion)
                            result.onSuccess { release ->
                                if (release != null) {
                                    availableRelease = release
                                    updateStatus = "Update ${release.tagName} available!"
                                } else {
                                    updateStatus = "Up to date ($installedVersion)"
                                }
                            }.onFailure { err ->
                                updateStatus = "Check failed: ${err.message ?: "Unknown error"}"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Check for Updates")
                }

                if (updateStatus.isNotEmpty()) {
                    Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                }

                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                availableRelease?.let { release ->
                    Button(
                        enabled = !isDownloading,
                        onClick = {
                            isDownloading = true
                            downloadProgress = 0f
                            updateStatus = "Downloading ${release.tagName}..."
                            scope.launch {
                                val dlResult = UpdateManager.downloadAndInstallApk(
                                    context = context,
                                    apkUrl = release.apkUrl,
                                    onProgress = { pct -> downloadProgress = pct }
                                )
                                isDownloading = false
                                dlResult.onFailure { err ->
                                    updateStatus = "In-app install failed (${err.message}). Opening browser..."
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl))
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Download & Install ${release.tagName}")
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
                        enabled = deleteConfirm == "DELETE",
                        onClick = onResetAll
                    ) {
                        Text("Reset")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun safeLoadEntries(storage: StorageManager): List<ExpenseEntry> {
    return try {
        storage.getEntries() ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

private fun readSafeDouble(prefs: SharedPreferences, key: String, fallback: Double): Double {
    return try {
        Double.fromBits(prefs.getLong(key, fallback.toBits()))
    } catch (_: ClassCastException) {
        fallback
    }
}

private fun applyDailyDeductionIfNeeded(
    prefs: SharedPreferences,
    storage: StorageManager,
    currentEntries: List<ExpenseEntry>
): List<ExpenseEntry> {
    val daily = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0)
    val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val lastDay = try {
        prefs.getString(KEY_LAST_DEDUCT_DAY, null)
    } catch (_: ClassCastException) {
        null
    }

    var updated = currentEntries
    if (daily > 0.0 && lastDay != null && lastDay != todayKey) {
        val autoEntry = ExpenseEntry(
            title = "Daily Auto-Deduction",
            amount = -abs(daily),
            type = TransactionType.EXPENSE
        )
        updated = listOf(autoEntry) + updated
        storage.saveEntries(updated)
    }
    prefs.edit().putString(KEY_LAST_DEDUCT_DAY, todayKey).apply()
    return updated
}

private fun formatDate(millis: Long): String {
    return SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(millis))
}


        
