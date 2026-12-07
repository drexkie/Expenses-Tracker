package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val PREFS_NAME = "expense_tracker_prefs"
private const val KEY_BALANCE = "total_balance"
private const val KEY_DAILY_DEDUCTION = "daily_deduction"
private const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
private const val KEY_DARK_MODE = "dark_mode"
private const val KEY_EXPENSES_JSON = "expenses_json"
private const val KEY_CUSTOM_RULES_JSON = "custom_category_rules_json"
private val APP_VERSION = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
private val VERSION_TAG = "v${BuildConfig.VERSION_NAME}"
private const val LATEST_RELEASE_API = "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"

private val CATEGORIES = listOf("Food", "Fare", "Bills", "Shopping", "Load", "Others")

data class ExpenseLog(
    val id: Long,
    val title: String,
    val amount: Double,
    val category: String,
    val timestamp: Long,
    val isIncome: Boolean = false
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
    var customRules by remember { mutableStateOf(loadCustomRules(prefs)) }
    var expenses by remember {
        mutableStateOf(applyDailyDeductionIfNeeded(prefs, loadExpenses(prefs)).second)
    }

    LaunchedEffect(Unit) {
        val (updatedBalance, updatedList) = applyDailyDeductionIfNeeded(prefs, expenses)
        totalBalance = updatedBalance
        expenses = updatedList
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
    }

    var itemTitle by remember { mutableStateOf("") }
    var itemAmount by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var pendingExpense by remember { mutableStateOf<Pair<String, Double>?>(null) }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<ExpenseLog?>(null) }

    val colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()
    val filteredExpenses = remember(expenses, selectedFilter) {
        if (selectedFilter == "All") expenses else expenses.filter { !it.isIncome && it.category == selectedFilter }
    }

    val periodTotals = remember(expenses) {
        val now = Calendar.getInstance()

        val startOfDay = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val startOfWeek = (now.clone() as Calendar).apply {
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val startOfMonth = (now.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val todaySpent = expenses.filter { !it.isIncome && it.timestamp >= startOfDay }.sumOf { it.amount }
        val weekSpent = expenses.filter { !it.isIncome && it.timestamp >= startOfWeek }.sumOf { it.amount }
        val monthSpent = expenses.filter { !it.isIncome && it.timestamp >= startOfMonth }.sumOf { it.amount }

        Triple(todaySpent, weekSpent, monthSpent)
    }

    fun commitExpense(title: String, amount: Double, category: String, rememberRule: Boolean) {
        val updatedRules = if (rememberRule) {
            customRules + (title.lowercase(Locale.US) to category)
        } else {
            customRules
        }
        val entry = ExpenseLog(
            id = System.nanoTime(),
            title = title,
            amount = amount,
            category = category,
            timestamp = System.currentTimeMillis(),
            isIncome = false
        )
        customRules = updatedRules
        expenses = listOf(entry) + expenses
        totalBalance -= amount
        itemTitle = ""
        itemAmount = ""
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
    }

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
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Current Balance", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = String.format(Locale.US, "₱%,.2f", totalBalance),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (totalBalance >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Today", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = String.format(Locale.US, "-₱%,.2f", periodTotals.first),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFEF4444)
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("This Week", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = String.format(Locale.US, "-₱%,.2f", periodTotals.second),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF22C55E)
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("This Month", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = String.format(Locale.US, "-₱%,.2f", periodTotals.third),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF22C55E)
                                )
                            }
                        }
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
                                val detected = detectCategory(cleanTitle, customRules)
                                if (detected != null) {
                                    commitExpense(cleanTitle, parsed, detected, false)
                                } else {
                                    pendingExpense = cleanTitle to parsed
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Expense")
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("All") + CATEGORIES) { cat ->
                        FilterChip(
                            selected = selectedFilter == cat,
                            onClick = { selectedFilter = cat },
                            label = { Text(cat) }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = filteredExpenses, key = { it.id }) { entry ->
                        ExpenseRowCard(
                            entry = entry,
                            onEdit = { editingLog = entry }
                        )
                    }
                }
            }
        }


                pendingExpense?.let { (title, amount) ->
            CategoryPickerDialog(
                title = title,
                amount = amount,
                onDismiss = { pendingExpense = null },
                onSelectCategory = { chosenCategory, rememberChoice ->
                    commitExpense(title, amount, chosenCategory, rememberChoice)
                    pendingExpense = null
                }
            )
        }

        if (showCashDialog) {
            AddCashDialog(
                onDismiss = { showCashDialog = false },
                onAddCash = { label, added ->
                    val cashEntry = ExpenseLog(
                        id = System.nanoTime(),
                        title = label,
                        amount = added,
                        category = "Cash In",
                        timestamp = System.currentTimeMillis(),
                        isIncome = true
                    )
                    expenses = listOf(cashEntry) + expenses
                    totalBalance += added
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                    showCashDialog = false
                }
            )
        }

        editingLog?.let { target ->
            EditExpenseDialog(
                entry = target,
                onDismiss = { editingLog = null },
                onSaveEdit = { newTitle, newAmount, newCategory ->
                    val diff = if (target.isIncome) {
                        newAmount - target.amount
                    } else {
                        target.amount - newAmount
                    }
                    totalBalance += diff
                    expenses = expenses.map { current ->
                        if (current.id == target.id) {
                            current.copy(
                                title = newTitle,
                                amount = newAmount,
                                category = if (target.isIncome) "Cash In" else newCategory
                            )
                        } else {
                            current
                        }
                    }
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                    editingLog = null
                },
                onDeleteEntry = {
                    // Only removes the log and adjusts balance; customRules stay saved.
                    totalBalance += if (target.isIncome) -target.amount else target.amount
                    expenses = expenses.filterNot { it.id == target.id }
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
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
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                },
                onSaveDailyDeduction = { newDaily ->
                    dailyDeduction = newDaily
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                },
                onExportLogs = {
                    val summary = expenses.joinToString("\n") {
                        val sign = if (it.isIncome) "+₱" else "-₱"
                        "${formatDate(it.timestamp)} | [${it.category}] ${it.title}: $sign${String.format(Locale.US, "%.2f", it.amount)}"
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
                    customRules = emptyMap()
                    prefs.edit()
                        .remove(KEY_LAST_DEDUCT_DAY)
                        .remove(KEY_CUSTOM_RULES_JSON)
                        .apply()
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPickerDialog(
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
                    "Couldn't auto-detect category for \"$title\" (₱${String.format(Locale.US, "%.2f", amount)}). Where should it go?",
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
                    Text(
                        "Remember \"$title\" for next time",
                        style = MaterialTheme.typography.bodySmall
                    )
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

@Composable
private fun ExpenseRowCard(
    entry: ExpenseLog,
    onEdit: () -> Unit
) {
    val amountColor = if (entry.isIncome) Color(0xFF22C55E) else Color(0xFFEF4444)
    val amountPrefix = if (entry.isIncome) "+₱" else "-₱"

    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.title, fontWeight = FontWeight.SemiBold)
                Text(
                    "${entry.category} • ${formatDate(entry.timestamp)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = String.format(Locale.US, "$amountPrefix%,.2f", entry.amount),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditExpenseDialog(
    entry: ExpenseLog,
    onDismiss: () -> Unit,
    onSaveEdit: (String, Double, String) -> Unit,
    onDeleteEntry: () -> Unit
) {
    var titleInput by remember(entry.id) { mutableStateOf(entry.title) }
    var amountInput by remember(entry.id) {
        mutableStateOf(String.format(Locale.US, "%.2f", entry.amount))
    }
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
                        Text("Delete This Log", color = Color(0xFFEF4444))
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
private fun AddCashDialog(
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


private fun detectCategory(title: String, customRules: Map<String, String>): String? {
    val clean = title.trim().lowercase(Locale.US)
    customRules[clean]?.let { return it }

    val keywordMap = mapOf(
        "Food" to listOf("food", "lunch", "dinner", "breakfast", "snack", "coffee", "kape", "milk tea", "milktea", "rice", "ulam", "bread", "jollibee", "mcdo", "chowking", "mang inasal", "water", "tubig", "burger", "pizza", "merienda"),
        "Fare" to listOf("fare", "pamasahe", "jeep", "jeepney", "tricycle", "trike", "bus", "van", "grab", "angkas", "maxim", "gas", "gasoline", "fuel", "motor", "parking", "toll"),
        "Bills" to listOf("bill", "electric", "electricity", "kuryente", "cotelco", "water bill", "internet", "wifi", "pldt", "globe", "converge", "rent", "boarding", "tuition"),
        "Shopping" to listOf("shop", "shopee", "lazada", "tiktok", "clothes", "shirt", "shoes", "grocery", "soap", "shampoo", "mall", "gaisano", "kcc", "sm"),
        "Load" to listOf("load", "promo", "data", "gcash", "maya", "smart", "tnt", "tm", "dito", "topup", "top up", "diamond", "dias")
    )

    for ((category, keywords) in keywordMap) {
        if (keywords.any { kw -> clean.contains(kw) }) {
            return category
        }
    }
    return null
}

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
        if (tag.isEmpty() || tag == VERSION_TAG) {
            return@withContext "Up to date ($VERSION_TAG)"
        }
        val assets = json.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val dlUrl = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotEmpty()) {
                return@withContext dlUrl
            }
        }
        htmlUrl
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
                category = "Bills",
                timestamp = System.currentTimeMillis(),
                isIncome = false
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
                        category = obj.optString("category", "Others"),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                        isIncome = obj.optBoolean("isIncome", false)
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun loadCustomRules(prefs: SharedPreferences): Map<String, String> {
    val raw = try {
        prefs.getString(KEY_CUSTOM_RULES_JSON, "{}") ?: "{}"
    } catch (_: ClassCastException) {
        "{}"
    }
    return try {
        val obj = JSONObject(raw)
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, obj.optString(k, "Others"))
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }
}

private fun persistState(
    prefs: SharedPreferences,
    balance: Double,
    dailyDeduction: Double,
    darkMode: Boolean,
    expenses: List<ExpenseLog>,
    customRules: Map<String, String>
) {
    val arr = JSONArray()
    expenses.forEach { item ->
        arr.put(
            JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("amount", item.amount)
                put("category", item.category)
                put("timestamp", item.timestamp)
                put("isIncome", item.isIncome)
            }
        )
    }
    val rulesObj = JSONObject()
    customRules.forEach { (k, v) -> rulesObj.put(k, v) }

    prefs.edit()
        .putLong(KEY_BALANCE, balance.toBits())
        .putLong(KEY_DAILY_DEDUCTION, dailyDeduction.toBits())
        .putBoolean(KEY_DARK_MODE, darkMode)
        .putString(KEY_EXPENSES_JSON, arr.toString())
        .putString(KEY_CUSTOM_RULES_JSON, rulesObj.toString())
        .apply()
}

private fun formatDate(millis: Long): String {
    return SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(millis))
}
