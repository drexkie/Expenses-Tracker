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
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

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

private fun readBundledWhatsNew(context: Context): String = try {
    context.assets.open("whats_new.txt").bufferedReader().use { it.readText() }.trim()
        .ifEmpty { defaultWhatsNewNotes() }
} catch (_: Exception) {
    defaultWhatsNewNotes()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseTrackerApp(
    prefs: SharedPreferences,
    vm: ExpenseViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val ui by vm.uiState.collectAsState()

    var showWhatsNewDialog by remember { mutableStateOf(prefs.getString(KEY_LAST_SEEN_WHATS_NEW_VER, "") != VERSION_TAG) }
    val whatsNewNotes = remember { readBundledWhatsNew(context) }
    var shouldQueueTutorial by remember { mutableStateOf(prefs.getString(KEY_LAST_SEEN_TUTORIAL_VER, "").isNullOrEmpty()) }
    var showTutorialDialog by remember { mutableStateOf(false) }

    var pendingExpense by remember { mutableStateOf<Pair<String, Double>?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupPayload?>(null) }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<ExpenseLog?>(null) }
    var entryError by remember { mutableStateOf<String?>(null) }

    val backupActions = rememberBackupActions(
        balance = ui.totalBalance,
        dailyDeduction = ui.dailyDeduction,
        monthlyBudget = ui.monthlyBudget,
        expenses = ui.expenses,
        customRules = ui.customRules,
        onBackupParsed = { pendingRestore = it },
        onMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
    )

    LaunchedEffect(Unit) {
        if (!showWhatsNewDialog && shouldQueueTutorial) {
            showTutorialDialog = true
            shouldQueueTutorial = false
        }
    }

    val colorScheme = if (ui.isDarkMode) darkColorScheme() else lightColorScheme()

    MaterialTheme(colorScheme = colorScheme) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Moxie Ledger", fontWeight = FontWeight.Bold)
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
                BalanceSummaryCard(
                    totalBalance = ui.totalBalance,
                    periodTotals = ui.periodTotals,
                    monthlyBudget = ui.monthlyBudget,
                    monthSpent = ui.monthSpent
                )
                QuickEntryRow(
                    itemTitle = vm.itemTitle,
                    itemAmount = vm.itemAmount,
                    errorMessage = entryError,
                    onTitleChange = { entryError = null; vm.onTitleChange(it) },
                    onAmountChange = { entryError = null; vm.onAmountChange(it) },
                    onSubmit = {
                        val parsed = vm.itemAmount.toDoubleOrNull()
                        val cleanTitle = vm.itemTitle.trim()
                        when {
                            cleanTitle.isEmpty() -> entryError = "Enter an item name."
                            parsed == null || parsed <= 0.0 -> entryError = "Enter a valid amount greater than 0."
                            parsed > MAX_AMOUNT_VALUE -> entryError = "Amount is too large."
                            else -> {
                                entryError = null
                                val detected = detectCategory(cleanTitle, ui.customRules)
                                if (detected != null) vm.commitExpense(cleanTitle, parsed, detected, false)
                                else pendingExpense = cleanTitle to parsed
                            }
                        }
                    }
                )
                SearchAndMonthBar(
                    searchQuery = ui.searchQuery,
                    onSearchChange = vm::onSearchChange,
                    selectedMonthKey = ui.selectedMonthKey,
                    availableMonths = ui.availableMonths,
                    onSelectMonth = vm::onSelectMonthKey
                )
                ui.activeBannerInfo?.let { (label, totals) ->
                    ActiveFilterBanner(label = label, totals = totals, onClear = vm::clearDateAndMonthFilters)
                }
                CategoryFilterRow(selectedFilter = ui.selectedFilter, onSelectFilter = vm::onSelectFilter)
                ExpenseLogsList(
                    filteredExpenses = ui.filteredExpenses,
                    emptyMessage = ui.emptyMessage,
                    onEditClick = { editingLog = it }
                )
            }
        }

        if (showSummaryDialog) {
            CategorySummaryDialog(expenses = ui.expenses, initialMonthKey = ui.selectedMonthKey) {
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
                    vm.commitExpense(title, amount, cat, rememberChoice)
                    pendingExpense = null
                }
            )
        }
        if (showCashDialog) {
            AddCashDialog(
                onDismiss = { showCashDialog = false },
                onAddCash = { label, added, ts ->
                    vm.addCash(label, added, ts)
                    showCashDialog = false
                }
            )
        }
        editingLog?.let { target ->
            EditExpenseDialog(
                entry = target,
                onDismiss = { editingLog = null },
                onSaveEdit = { newTitle, newAmount, newCategory, newTs ->
                    vm.editEntry(target, newTitle, newAmount, newCategory, newTs)
                    editingLog = null
                },
                onDeleteEntry = {
                    vm.deleteEntry(target)
                    editingLog = null
                }
            )
        }
        pendingRestore?.let { payload ->
            RestoreConfirmDialog(
                payload = payload,
                onConfirm = {
                    vm.restoreBackup(payload)
                    pendingRestore = null
                    scope.launch { snackbarHostState.showSnackbar("Restored ${payload.expenses.size} logs!") }
                },
                onDismiss = { pendingRestore = null }
            )
        }
        if (showRulesDialog) {
            CustomRulesDialog(
                rules = ui.customRules,
                onDeleteRule = vm::deleteCustomRule,
                onDismiss = { showRulesDialog = false }
            )
        }
        if (showSettingsDialog) {
            SettingsDialog(
                isDarkMode = ui.isDarkMode,
                dailyDeduction = ui.dailyDeduction,
                monthlyBudget = ui.monthlyBudget,
                customRulesCount = ui.customRules.size,
                selectedDateKey = ui.selectedDateKey,
                expenses = ui.expenses,
                onToggleDarkMode = vm::toggleDarkMode,
                onSaveDailyDeduction = vm::saveDailyDeduction,
                onSaveMonthlyBudget = vm::saveMonthlyBudget,
                onOpenCustomRules = { showSettingsDialog = false; showRulesDialog = true },
                onSelectDateKey = vm::onSelectDateKey,
                onOpenTutorial = { showSettingsDialog = false; showTutorialDialog = true },
                onShowWhatsNew = { showSettingsDialog = false; showWhatsNewDialog = true },
                onBackupJson = { showSettingsDialog = false; backupActions.launchBackupJson() },
                onRestoreJson = { showSettingsDialog = false; backupActions.launchRestoreJson() },
                onExportCsv = { showSettingsDialog = false; backupActions.launchExportCsv() },
                onShareLogs = { shareExpenseLogs(context, ui.totalBalance, ui.expenses) },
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
                    vm.resetAll()
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}
