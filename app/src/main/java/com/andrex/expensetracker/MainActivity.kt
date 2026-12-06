package com.drexkie.expensetracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS_NAME = "expense_tracker_prefs"
private const val KEY_BALANCE = "total_balance"
private const val KEY_DAILY_DEDUCTION = "daily_deduction"
private const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
private const val KEY_DARK_MODE = "dark_mode"
private const val KEY_EXPENSES_JSON = "expenses_json"
private const val APP_VERSION = "v1.0.6"
private const val LATEST_RELEASE_API = "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"

data class ExpenseLog(
    val id: Long,
    val title: String,
    val amount: Double,
    val timestamp: Long
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        setContent {
            ExpenseTrackerApp(prefs = prefs)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseTrackerApp(prefs: SharedPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isDarkMode by remember { mutableStateOf(prefs.getBoolean(KEY_DARK_MODE, true)) }
    var totalBalance by remember { mutableStateOf(readSafeDouble(prefs, KEY_BALANCE, 0.0)) }
    var dailyDeduction by remember { mutableStateOf(readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0)) }
    var expenses by remember {
        mutableStateOf(applyDailyDeductionIfNeeded(prefs, loadExpenses(prefs)).second)
    }

    LaunchedEffect(Unit) {
        val (updatedBalance, updatedList) = applyDailyDeductionIfNeeded(prefs, expenses)
        totalBalance = updatedBalance
        expenses = updatedList
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
    }

    var itemTitle by remember { mutableStateOf("") }
    var itemAmount by remember { mutableStateOf("") }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<ExpenseLog?>(null) }

    val colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Expense Tracker", fontWeight = FontWeight.Bold)
                            Text(APP_VERSION, style = MaterialTheme.typography.labelSmall)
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
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Wallet Balance", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = String.format(Locale.US, "₱%,.2f", totalBalance),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (totalBalance >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = itemTitle,
                        onValueChange = { itemTitle = it },
                        label = { Text("Item") },
                        singleLine = true,
                        colors = themedFieldColors(isDarkMode),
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
                        colors = themedFieldColors(isDarkMode),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.9f)
                    )
                    FilledIconButton(
                        onClick = {
                            val parsed = itemAmount.toDoubleOrNull() ?: 0.0
                            val cleanTitle = itemTitle.trim()
                            if (cleanTitle.isNotEmpty() && parsed > 0.0) {
                                val entry = ExpenseLog(
                                    id = System.nanoTime(),
                                    title = cleanTitle,
                                    amount = parsed,
                                    timestamp = System.currentTimeMillis()
                                )
                                expenses = listOf(entry) + expenses
                                totalBalance -= parsed
                                itemTitle = ""
                                itemAmount = ""
                                persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Expense")
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = expenses, key = { it.id }) { entry ->
                        ExpenseRowCard(
                            entry = entry,
                            onEdit = { editingLog = entry }
                        )
                    }
                }
            }
        }

        if (showCashDialog) {
            AddCashDialog(
                isDarkMode = isDarkMode,
                onDismiss = { showCashDialog = false },
                onAddCash = { added ->
                    totalBalance += added
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                    showCashDialog = false
                }
            )
        }

        editingLog?.let { target ->
            EditExpenseDialog(
                entry = target,
                isDarkMode = isDarkMode,
                onDismiss = { editingLog = null },
                onSaveEdit = { newTitle, newAmount ->
                    val diff = target.amount - newAmount
                    totalBalance += diff
                    expenses = expenses.map { current ->
                        if (current.id == target.id) {
                            current.copy(title = newTitle, amount = newAmount)
                        } else {
                            current
                        }
                    }
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                    editingLog = null
                },
                onDeleteEntry = {
                    totalBalance += target.amount
                    expenses = expenses.filterNot { it.id == target.id }
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                    editingLog = null
                }
            )
        }

        if (showSettingsDialog) {
            SettingsDialog(
                isDarkMode = isDarkMode,
                dailyDeduction = dailyDeduction,
                expenses = expenses,
                onToggleDarkMode = { enabled ->
                    isDarkMode = enabled
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                },
                onSaveDailyDeduction = { newDaily ->
                    dailyDeduction = newDaily
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                },
                onExportLogs = {
                    val summary = expenses.joinToString("\n") {
                        "${formatDate(it.timestamp)} | ${it.title}: -₱${String.format(Locale.US, "%.2f", it.amount)}"
                    }.ifEmpty { "No expense logs." }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Balance: ₱${String.format(Locale.US, "%.2f", totalBalance)}\n\n$summary")
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Logs"))
                },
                onCheckUpdate = { onResult ->
                    scope.launch {
                        onResult(fetchLatestReleaseStatus())
                    }
                },
                onResetAll = {
                    totalBalance = 0.0
                    dailyDeduction = 0.0
                    expenses = emptyList()
                    prefs.edit().remove(KEY_LAST_DEDUCT_DAY).apply()
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses)
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}

@Composable
private fun ExpenseRowCard(
    entry: ExpenseLog,
    onEdit: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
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
                text = String.format(Locale.US, "-₱%,.2f", entry.amount),
                fontWeight = FontWeight.Bold,
                color = Color(0xFFEF4444),
                modifier = Modifier.padding(end = 8.dp)
            )
            IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Edit, contentDescription = "Edit")
            }
        }
    }
}

@Composable
private fun EditExpenseDialog(
    entry: ExpenseLog,
    isDarkMode: Boolean,
    onDismiss: () -> Unit,
    onSaveEdit: (String, Double) -> Unit,
    onDeleteEntry: () -> Unit
) {
    var titleInput by remember(entry.id) { mutableStateOf(entry.title) }
    var amountInput by remember(entry.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", entry.amount))
    }
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Item") },
                    singleLine = true,
                    colors = themedFieldColors(isDarkMode)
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
                    colors = themedFieldColors(isDarkMode),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                if (!confirmDelete) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete This Log", color = Color(0xFFEF4444))
                    }
                } else {
                    Button(
                        onClick = onDeleteEntry,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Confirm Delete & Refund ₱${String.format(Locale.US, "%.2f", entry.amount)}")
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
                        onSaveEdit(cleanTitle, parsedAmount)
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
    isDarkMode: Boolean,
    onDismiss: () -> Unit,
    onAddCash: (Double) -> Unit
) {
    var cashInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Cash (₱)") },
        text = {
            OutlinedTextField(
                value = cashInput,
                onValueChange = { raw ->
                    if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                        cashInput = raw
                    }
                },
                label = { Text("Amount") },
                singleLine = true,
                colors = themedFieldColors(isDarkMode),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val amt = cashInput.toDoubleOrNull() ?: 0.0
                    if (amt > 0.0) onAddCash(amt)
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
    isDarkMode: Boolean,
    dailyDeduction: Double,
    expenses: List<ExpenseLog>,
    onToggleDarkMode: (Boolean) -> Unit,
    onSaveDailyDeduction: (Double) -> Unit,
    onExportLogs: () -> Unit,
    onCheckUpdate: ((String) -> Unit) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var dailyInput by remember {
        mutableStateOf(if (dailyDeduction == 0.0) "" else String.format(Locale.US, "%.2f", dailyDeduction))
    }
    var updateStatus by remember { mutableStateOf("") }
    var downloadUrl by remember { mutableStateOf<String?>(null) }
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
                        colors = themedFieldColors(isDarkMode),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onSaveDailyDeduction(dailyInput.toDoubleOrNull() ?: 0.0) }) {
                        Text("Save")
                    }
                }

                OutlinedButton(onClick = onExportLogs, modifier = Modifier.fillMaxWidth()) {
                    Text("Export / Share Logs (${expenses.size})")
                }

                HorizontalDivider()
                Text("Installed Version: $APP_VERSION")
                OutlinedButton(
                    onClick = {
                        updateStatus = "Checking..."
                        downloadUrl = null
                        onCheckUpdate { result ->
                            if (result.startsWith("http")) {
                                updateStatus = "Update available!"
                                downloadUrl = result
                            } else {
                                updateStatus = result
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
                downloadUrl?.let { url ->
                    Button(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Download APK")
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
                        colors = themedFieldColors(isDarkMode),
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

@Composable
private fun themedFieldColors(isDarkMode: Boolean) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = if (isDarkMode) Color.White else Color.Black,
    unfocusedTextColor = if (isDarkMode) Color.White else Color.Black
)

private suspend fun fetchLatestReleaseStatus(): String = withContext(Dispatchers.IO) {
    val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        connectTimeout = 8000
        readTimeout = 8000
    }
    try {
        val code = conn.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            return@withContext "Check failed: HTTP $code"
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "")
        val htmlUrl = json.optString("html_url", "https://github.com/drexkie/Expenses-Tracker/releases")
        val assets = json.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val dlUrl = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotEmpty()) {
                return@withContext dlUrl
            }
        }
        if (tag.isNotEmpty() && tag != APP_VERSION) htmlUrl else "Up to date ($APP_VERSION)"
    } catch (e: Exception) {
        "Check failed: ${e.message ?: "Network error"}"
    } finally {
        conn.disconnect()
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
    currentList: List<ExpenseLog>
): Pair<Double, List<ExpenseLog>> {
    var bal = readSafeDouble(prefs, KEY_BALANCE, 0.0)
    val daily = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0)
    val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val lastDay = try {
        prefs.getString(KEY_LAST_DEDUCT_DAY, null)
    } catch (_: ClassCastException) {
        null
    }
    var list = currentList
    if (daily > 0.0 && lastDay != null && lastDay != todayKey) {
        bal -= daily
        list = listOf(
            ExpenseLog(
                id = System.nanoTime(),
                title = "Daily Auto-Deduction",
                amount = daily,
                timestamp = System.currentTimeMillis()
            )
        ) + list
    }
    prefs.edit().putString(KEY_LAST_DEDUCT_DAY, todayKey).apply()
    return bal to list
}

private fun loadExpenses(prefs: SharedPreferences): List<ExpenseLog> {
    val raw = try {
        prefs.getString(KEY_EXPENSES_JSON, "[]") ?: "[]"
    } catch (_: ClassCastException) {
        "[]"
    }
    return try {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    ExpenseLog(
                        id = obj.optLong("id", System.nanoTime() + i),
                        title = obj.optString("title", ""),
                        amount = obj.optDouble("amount", 0.0),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun persistState(
    prefs: SharedPreferences,
    balance: Double,
    dailyDeduction: Double,
    darkMode: Boolean,
    expenses: List<ExpenseLog>
) {
    val arr = JSONArray()
    expenses.forEach { item ->
        arr.put(
            JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("amount", item.amount)
                put("timestamp", item.timestamp)
            }
        )
    }
    prefs.edit()
        .putLong(KEY_BALANCE, balance.toBits())
        .putLong(KEY_DAILY_DEDUCTION, dailyDeduction.toBits())
        .putBoolean(KEY_DARK_MODE, darkMode)
        .putString(KEY_EXPENSES_JSON, arr.toString())
        .apply()
}

private fun formatDate(millis: Long): String {
    return SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(millis))
}

