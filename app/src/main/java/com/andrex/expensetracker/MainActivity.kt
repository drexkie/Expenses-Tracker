package com.andrex.expensetracker

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        DailyReviewWorker.schedule10PMReview(this)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        setContent { ExpenseTrackerApp(prefs = prefs) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseTrackerApp(prefs: SharedPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var isDarkMode by remember { mutableStateOf(prefs.getBoolean(KEY_DARK_MODE, true)) }
    var totalBalance by remember { mutableStateOf(readSafeDouble(prefs, KEY_BALANCE, 0.0)) }
    var dailyDeduction by remember { mutableStateOf(readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0)) }
    var customRules by remember { mutableStateOf(loadCustomRules(prefs)) }
    var expenses by remember { mutableStateOf(loadExpenses(prefs)) }

    var showWhatsNewDialog by remember { mutableStateOf(prefs.getString(KEY_LAST_SEEN_WHATS_NEW_VER, "") != VERSION_TAG) }
    var whatsNewNotes by remember { mutableStateOf(defaultWhatsNewNotes()) }
    var shouldQueueTutorial by remember { mutableStateOf(prefs.getString(KEY_LAST_SEEN_TUTORIAL_VER, "") != VERSION_TAG) }
    var showTutorialDialog by remember { mutableStateOf(false) }

    var itemTitle by remember { mutableStateOf("") }
    var itemAmount by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedDateKey by remember { mutableStateOf<String?>(null) }
    var selectedMonthKey by remember { mutableStateOf<String?>(null) }

    var pendingExpense by remember { mutableStateOf<Pair<String, Double>?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupPayload?>(null) }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<ExpenseLog?>(null) }

    val backupActions = rememberBackupActions(
        balance = totalBalance,
        dailyDeduction = dailyDeduction,
        expenses = expenses,
        customRules = customRules,
        onBackupParsed = { pendingRestore = it },
        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
    )

    LaunchedEffect(Unit) {
        val (updatedBalance, updatedList) = applyDailyDeductionIfNeeded(prefs, expenses)
        totalBalance = updatedBalance
        expenses = updatedList
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)

        if (showWhatsNewDialog) {
            fetchCurrentReleaseNotes(VERSION_TAG)?.let { whatsNewNotes = it }
        } else if (shouldQueueTutorial) {
            showTutorialDialog = true
            shouldQueueTutorial = false
        }
    }

    val colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()
    val availableMonths = remember(expenses) { availableMonthKeys(expenses) }
    val periodTotals = remember(expenses) { computePeriodTotals(expenses) }

    val filteredExpenses = remember(expenses, selectedFilter, selectedDateKey, selectedMonthKey, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        expenses.filter { entry ->
            val matchesDate = selectedDateKey == null || toDateKey(entry.timestamp) == selectedDateKey
            val matchesMonth = selectedMonthKey == null || toMonthKey(entry.timestamp) == selectedMonthKey
            val matchesCategory = selectedFilter == "All" || (!entry.isIncome && entry.category == selectedFilter)
            val matchesSearch = q.isEmpty() ||
                entry.title.lowercase(Locale.US).contains(q) ||
                entry.category.lowercase(Locale.US).contains(q)
            matchesDate && matchesMonth && matchesCategory && matchesSearch
        }
    }

    val activeBannerInfo = remember(expenses, selectedDateKey, selectedMonthKey) {
        when {
            selectedDateKey != null -> {
                val key = selectedDateKey!!
                val logs = expenses.filter { toDateKey(it.timestamp) == key }
                val spent = logs.filter { !it.isIncome }.sumOf { it.amount }
                val added = logs.filter { it.isIncome }.sumOf { it.amount }
                "Date Filter: ${formatDisplayDateKey(key)}" to (spent to added)
            }
            selectedMonthKey != null -> {
                val key = selectedMonthKey!!
                val logs = expenses.filter { toMonthKey(it.timestamp) == key }
                val spent = logs.filter { !it.isIncome }.sumOf { it.amount }
                val added = logs.filter { it.isIncome }.sumOf { it.amount }
                "Month Filter: ${formatDisplayMonthKey(key)}" to (spent to added)
            }
            else -> null
        }
    }

    val emptyMessage = remember(selectedDateKey, selectedMonthKey, searchQuery, selectedFilter) {
        when {
            searchQuery.isNotBlank() -> "No logs matching \"${searchQuery.trim()}\"."
            selectedDateKey != null -> "No logs recorded on ${formatDisplayDateKey(selectedDateKey!!)}."
            selectedMonthKey != null -> "No logs recorded in ${formatDisplayMonthKey(selectedMonthKey!!)}."
            selectedFilter != "All" -> "No $selectedFilter expenses found."
            else -> "No logs yet. Add your first expense above."
        }
    }

    fun saveAll() = persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)

    fun commitExpense(title: String, amount: Double, category: String, rememberRule: Boolean) {
        if (rememberRule) customRules = customRules + (title.lowercase(Locale.US) to category)
        val entry = ExpenseLog(System.nanoTime(), title, amount, category, System.currentTimeMillis(), false)
        expenses = listOf(entry) + expenses
        totalBalance -= amount
        itemTitle = ""
        itemAmount = ""
        saveAll()
    }

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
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
                            Text("+ Cash", color = GreenPositive, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { showSummaryDialog = true }) {
                            Icon(Icons.Default.PieChart, contentDescription = "Spending Summary")
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BalanceSummaryCard(totalBalance = totalBalance, periodTotals = periodTotals)
                QuickEntryRow(
                    itemTitle = itemTitle,
                    itemAmount = itemAmount,
                    onTitleChange = { itemTitle = it },
                    onAmountChange = { itemAmount = it },
                    onSubmit = {
                        val parsed = itemAmount.toDoubleOrNull() ?: 0.0
                        val cleanTitle = itemTitle.trim()
                        if (cleanTitle.isNotEmpty() && parsed > 0.0) {
                            val detected = detectCategory(cleanTitle, customRules)
                            if (detected != null) commitExpense(cleanTitle, parsed, detected, false)
                            else pendingExpense = cleanTitle to parsed
                        }
                    }
                )
                SearchAndMonthBar(
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    selectedMonthKey = selectedMonthKey,
                    availableMonths = availableMonths,
                    onSelectMonth = { month ->
                        selectedMonthKey = month
                        if (month != null) selectedDateKey = null
                    }
                )
                activeBannerInfo?.let { (label, totals) ->
                    ActiveFilterBanner(label = label, totals = totals) {
                        selectedDateKey = null
                        selectedMonthKey = null
                    }
                }
                CategoryFilterRow(selectedFilter = selectedFilter, onSelectFilter = { selectedFilter = it })
                ExpenseLogsList(
                    filteredExpenses = filteredExpenses,
                    emptyMessage = emptyMessage,
                    onEditClick = { editingLog = it }
                )
            }
        }

        if (showSummaryDialog) {
            CategorySummaryDialog(expenses = expenses, initialMonthKey = selectedMonthKey) {
                showSummaryDialog = false
            }
        }
        if (showWhatsNewDialog) {
            WhatsNewDialog(versionTag = VERSION_TAG, notes = whatsNewNotes) {
                prefs.edit().putString(KEY_LAST_SEEN_WHATS_NEW_VER, VERSION_TAG).apply()
                showWhatsNewDialog = false
                if (shouldQueueTutorial) {
                    showTutorialDialog = true
                    shouldQueueTutorial = false
                }
            }
        }
        if (showTutorialDialog) {
            TutorialDialog(versionTag = VERSION_TAG) {
                prefs.edit().putString(KEY_LAST_SEEN_TUTORIAL_VER, VERSION_TAG).apply()
                showTutorialDialog = false
            }
        }
        pendingExpense?.let { (title, amount) ->
            CategoryPickerDialog(
                title = title,
                amount = amount,
                onDismiss = { pendingExpense = null },
                onSelectCategory = { cat, rememberChoice ->
                    commitExpense(title, amount, cat, rememberChoice)
                    pendingExpense = null
                }
            )
        }
        if (showCashDialog) {
            AddCashDialog(
                onDismiss = { showCashDialog = false },
                onAddCash = { label, added ->
                    val cashEntry = ExpenseLog(System.nanoTime(), label, added, "Cash In", System.currentTimeMillis(), true)
                    expenses = listOf(cashEntry) + expenses
                    totalBalance += added
                    saveAll()
                    showCashDialog = false
                }
            )
        }
        editingLog?.let { target ->
            EditExpenseDialog(
                entry = target,
                onDismiss = { editingLog = null },
                onSaveEdit = { newTitle, newAmount, newCategory ->
                    totalBalance += if (target.isIncome) newAmount - target.amount else target.amount - newAmount
                    expenses = expenses.map { cur ->
                        if (cur.id == target.id) {
                            cur.copy(title = newTitle, amount = newAmount, category = if (target.isIncome) "Cash In" else newCategory)
                        } else cur
                    }
                    saveAll()
                    editingLog = null
                },
                onDeleteEntry = {
                    totalBalance += if (target.isIncome) -target.amount else target.amount
                    expenses = expenses.filterNot { it.id == target.id }
                    saveAll()
                    editingLog = null
                }
            )
        }
        pendingRestore?.let { payload ->
            RestoreConfirmDialog(
                payload = payload,
                onConfirm = {
                    totalBalance = payload.balance
                    dailyDeduction = payload.dailyDeduction
                    expenses = payload.expenses
                    customRules = payload.customRules
                    selectedDateKey = null
                    selectedMonthKey = null
                    searchQuery = ""
                    saveAll()
                    pendingRestore = null
                    scope.launch { snackbarHostState.showSnackbar("Restored ${payload.expenses.size} logs!") }
                },
                onDismiss = { pendingRestore = null }
            )
        }
        if (showSettingsDialog) {
            SettingsDialog(
                isDarkMode = isDarkMode,
                dailyDeduction = dailyDeduction,
                selectedDateKey = selectedDateKey,
                expenses = expenses,
                onToggleDarkMode = { isDarkMode = it; saveAll() },
                onSaveDailyDeduction = { dailyDeduction = it; saveAll() },
                onSelectDateKey = { key -> selectedDateKey = key; if (key != null) selectedMonthKey = null },
                onOpenTutorial = { showSettingsDialog = false; showTutorialDialog = true },
                onShowWhatsNew = { showSettingsDialog = false; showWhatsNewDialog = true },
                onBackupJson = { showSettingsDialog = false; backupActions.launchBackupJson() },
                onRestoreJson = { showSettingsDialog = false; backupActions.launchRestoreJson() },
                onExportCsv = { showSettingsDialog = false; backupActions.launchExportCsv() },
                onShareLogs = { shareExpenseLogs(context, totalBalance, expenses) },
                onCheckUpdate = { onResult ->
                    scope.launch {
                        UpdateManager.checkForUpdate(VERSION_TAG)
                            .onSuccess { rel ->
                                onResult(if (rel != null) UpdateResult.Available(rel.tagName, rel.apkUrl) else UpdateResult.UpToDate)
                            }
                            .onFailure { err -> onResult(UpdateResult.Error(err.message ?: "Update check failed")) }
                    }
                },
                onResetAll = {
                    totalBalance = 0.0; dailyDeduction = 0.0
                    expenses = emptyList(); customRules = emptyMap()
                    selectedDateKey = null; selectedMonthKey = null; searchQuery = ""
                    prefs.edit().remove(KEY_LAST_DEDUCT_DAY).remove(KEY_CUSTOM_RULES_JSON).apply()
                    saveAll()
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}
