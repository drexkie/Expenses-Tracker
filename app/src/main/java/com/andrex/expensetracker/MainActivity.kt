    package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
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
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

private const val PREFS_NAME = "expense_tracker_prefs"
private const val KEY_BALANCE = "total_balance"
private const val KEY_DAILY_DEDUCTION = "daily_deduction"
private const val KEY_DARK_MODE = "dark_mode"
private const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
private const val KEY_CUSTOM_RULES_JSON = "custom_category_rules_json"
private const val KEY_LAST_SEEN_WHATS_NEW_VER = "last_seen_whats_new_ver"
private const val KEY_LAST_SEEN_TUTORIAL_VER = "last_seen_tutorial_ver"
private const val KEY_DELETED_HARDWIRED_ITEMS_JSON = "deleted_hardwired_items_json"

internal val VERSION_TAG = "v${BuildConfig.VERSION_NAME}"
internal val APP_VERSION = "$VERSION_TAG (Build ${BuildConfig.VERSION_CODE})"
internal const val REPO_RELEASES_URL = "https://github.com/drexkie/Expenses-Tracker/releases/latest"
internal const val LATEST_RELEASE_API = "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"

internal val CATEGORIES = listOf("Food", "Fare", "Bills", "Shopping", "Load", "Others")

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
    var deletedHardwiredItems by remember { mutableStateOf(loadDeletedHardwiredItems(prefs)) }
    var expenses by remember {
        mutableStateOf(applyDailyDeductionIfNeeded(prefs, loadExpenses(prefs)).second)
    }

    var showWhatsNewDialog by remember {
        mutableStateOf(prefs.getString(KEY_LAST_SEEN_WHATS_NEW_VER, "") != VERSION_TAG)
    }
    var whatsNewNotes by remember { mutableStateOf(defaultWhatsNewNotes()) }
    var shouldQueueTutorial by remember {
        mutableStateOf(prefs.getString(KEY_LAST_SEEN_TUTORIAL_VER, "") != VERSION_TAG)
    }
    var showTutorialDialog by remember { mutableStateOf(false) }
    var selectedDateKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val (updatedBalance, updatedList) = applyDailyDeductionIfNeeded(prefs, expenses)
        totalBalance = updatedBalance
        expenses = updatedList
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)

        if (showWhatsNewDialog) {
            val fetchedNotes = fetchCurrentReleaseNotes(VERSION_TAG)
            if (!fetchedNotes.isNullOrBlank()) {
                whatsNewNotes = fetchedNotes
            }
        } else if (shouldQueueTutorial) {
            showTutorialDialog = true
            shouldQueueTutorial = false
        }
    }

    var itemTitle by remember { mutableStateOf("") }
    var itemAmount by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var pendingExpense by remember { mutableStateOf<Pair<String, Double>?>(null) }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<ExpenseLog?>(null) }

    val colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()

    val filteredExpenses = remember(expenses, selectedFilter, selectedDateKey) {
        expenses.filter { entry ->
            val matchesDate = selectedDateKey == null || toDateKey(entry.timestamp) == selectedDateKey
            val matchesCategory = selectedFilter == "All" || (!entry.isIncome && entry.category == selectedFilter)
            matchesDate && matchesCategory
        }
    }

    val selectedDateTotals: Pair<Double, Double>? = remember(expenses, selectedDateKey) {
        val activeKey = selectedDateKey ?: return@remember null
        val dayLogs = expenses.filter { toDateKey(it.timestamp) == activeKey }
        val spent: Double = dayLogs.filter { !it.isIncome }.sumOf { it.amount }
        val added: Double = dayLogs.filter { it.isIncome }.sumOf { it.amount }
        Pair(spent, added)
    }

    val periodTotals: Triple<Double, Double, Double> = remember(expenses) {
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

        val todaySpent: Double = expenses.filter { !it.isIncome && it.timestamp >= startOfDay }.sumOf { it.amount }
        val weekSpent: Double = expenses.filter { !it.isIncome && it.timestamp >= startOfWeek }.sumOf { it.amount }
        val monthSpent: Double = expenses.filter { !it.isIncome && it.timestamp >= startOfMonth }.sumOf { it.amount }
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
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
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
                            val normalizedKey = cleanTitle.lowercase(Locale.US)
                            if (deletedHardwiredItems.any { it.title.lowercase(Locale.US) == normalizedKey && !it.isIncome }) {
                                Toast.makeText(
                                    context,
                                    "\"$cleanTitle\" is locked as deleted in the hardwired registry.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else if (cleanTitle.isNotEmpty() && parsed > 0.0) {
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

                selectedDateKey?.let { activeKey ->
                    val totals = selectedDateTotals ?: Pair(0.0, 0.0)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Date Filter: ${formatDisplayDateKey(activeKey)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = String.format(Locale.US, "Spent: -₱%,.2f  •  Added: +₱%,.2f", totals.first, totals.second),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            IconButton(onClick = { selectedDateKey = null }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear Date Filter")
                            }
                        }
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

                if (filteredExpenses.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyMsg = selectedDateKey?.let {
                            "No logs recorded on ${formatDisplayDateKey(it)}."
                        } ?: "No logs found."
                        Text(
                            text = emptyMsg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = filteredExpenses, key = { it.id }) { entry ->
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
                                    IconButton(onClick = { editingLog = entry }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showWhatsNewDialog) {
            WhatsNewDialog(
                versionTag = VERSION_TAG,
                notes = whatsNewNotes,
                onDismiss = {
                    prefs.edit().putString(KEY_LAST_SEEN_WHATS_NEW_VER, VERSION_TAG).apply()
                    showWhatsNewDialog = false
                    if (shouldQueueTutorial) {
                        showTutorialDialog = true
                        shouldQueueTutorial = false
                    }
                }
            )
        }

        if (showTutorialDialog) {
            TutorialDialog(
                versionTag = VERSION_TAG,
                onFinish = {
                    prefs.edit().putString(KEY_LAST_SEEN_TUTORIAL_VER, VERSION_TAG).apply()
                    showTutorialDialog = false
                }
            )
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
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                    showCashDialog = false
                }
            )
        }

        editingLog?.let { target ->
            EditExpenseDialog(
                entry = target,
                onDismiss = { editingLog = null },
                onSaveEdit = { newTitle, newAmount, newCategory ->
                    val diff = if (target.isIncome) newAmount - target.amount else target.amount - newAmount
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
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                    editingLog = null
                },
                onDeleteEntry = {
                    totalBalance += if (target.isIncome) -target.amount else target.amount
                    expenses = expenses.filterNot { it.id == target.id }
                    deletedHardwiredItems = deletedHardwiredItems + target
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                    editingLog = null
                }
            )
        }

        if (showSettingsDialog) {
            SettingsDialog(
                isDarkMode = isDarkMode,
                dailyDeduction = dailyDeduction,
                selectedDateKey = selectedDateKey,
                expenses = expenses,
                deletedHardwiredItems = deletedHardwiredItems,
                onClearDeletedHardwired = {
                    deletedHardwiredItems = emptyList()
                    prefs.edit().remove(KEY_DELETED_HARDWIRED_ITEMS_JSON).apply()
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                },
                onToggleDarkMode = { enabled ->
                    isDarkMode = enabled
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                },
                onSaveDailyDeduction = { newDaily ->
                    dailyDeduction = newDaily
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                },
                onSelectDateKey = { selectedDateKey = it },
                onOpenTutorial = {
                    showSettingsDialog = false
                    showTutorialDialog = true
                },
                onShowWhatsNew = {
                    showSettingsDialog = false
                    showWhatsNewDialog = true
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
                    selectedDateKey = null
                    prefs.edit()
                        .remove(KEY_LAST_DEDUCT_DAY)
                        .remove(KEY_CUSTOM_RULES_JSON)
                        .remove(KEY_DELETED_HARDWIRED_ITEMS_JSON)
                        .apply()
                    deletedHardwiredItems = emptyList()
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules, deletedHardwiredItems)
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}
