package com.andrex.expensetracker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var launchAction by mutableStateOf<String?>(null)

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launchAction = intent?.action
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        DailyReviewWorker.schedule10PMReview(this)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        setContent {
            ExpenseTrackerApp(
                prefs = prefs,
                pendingLaunchAction = launchAction,
                onConsumeLaunchAction = { launchAction = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchAction = intent.action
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
    pendingLaunchAction: String?,
    onConsumeLaunchAction: () -> Unit,
    vm: ExpenseViewModel = viewModel()
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val lifecycleOwner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val itemFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val ui by vm.uiState.collectAsState()

    var showWhatsNewDialog by remember { mutableStateOf(prefs.getString(KEY_LAST_SEEN_WHATS_NEW_VER, "") != VERSION_TAG) }
    val whatsNewNotes = remember { readBundledWhatsNew(context) }
    var shouldQueueTutorial by remember { mutableStateOf(prefs.getString(KEY_LAST_SEEN_TUTORIAL_VER, "").isNullOrEmpty()) }
    var showTutorialDialog by remember { mutableStateOf(false) }

    var pendingExpense by remember { mutableStateOf<Pair<String, Double>?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupPayload?>(null) }
    var pendingCsvImport by remember { mutableStateOf<CsvImportPayload?>(null) }
    var showCashDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }
    var showBudgetsDialog by remember { mutableStateOf(false) }
    var showBillsDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<ExpenseLog?>(null) }
    var entryError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshMaintenanceIfNeeded()
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(pendingLaunchAction, showWhatsNewDialog, showTutorialDialog) {
        if (pendingLaunchAction == null || showWhatsNewDialog || showTutorialDialog) return@LaunchedEffect
        when (pendingLaunchAction) {
            ACTION_ADD_CASH -> {
                showCashDialog = true
                onConsumeLaunchAction()
            }
            ACTION_ADD_EXPENSE -> {
                listState.animateScrollToItem(1)
                delay(120)
                runCatching {
                    itemFocusRequester.requestFocus()
                    keyboardController?.show()
                }
                onConsumeLaunchAction()
            }
        }
    }

    val backupActions = rememberBackupActions(
        balance = ui.totalBalance,
        dailyDeduction = ui.dailyDeduction,
        monthlyBudget = ui.monthlyBudget,
        expenses = ui.expenses,
        customRules = ui.customRules,
        categoryBudgets = ui.categoryBudgets,
        recurringBills = ui.recurringBills,
        isDarkMode = ui.isDarkMode,
        onBackupParsed = { pendingRestore = it },
        onCsvParsed = { pendingCsvImport = it },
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
            ExpenseLogsFeed(
                listState = listState,
                filteredExpenses = ui.filteredExpenses,
                emptyMessage = ui.emptyMessage,
                modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding(),
                onEditClick = { editingLog = it }
            ) {
                item(key = "balance_card") {
                    BalanceSummaryCard(
                        totalBalance = ui.totalBalance,
                        periodTotals = ui.periodTotals,
                        monthlyBudget = ui.monthlyBudget,
                        monthSpent = ui.monthSpent,
                        categoryBudgets = ui.categoryBudgets,
                        categorySpentThisMonth = ui.categorySpentThisMonth,
                        dailyDeduction = ui.dailyDeduction,
                        activeBillsCount = ui.recurringBills.count { it.enabled },
                        onOpenBudgets = { showBudgetsDialog = true },
                        onOpenBills = { showBillsDialog = true }
                    )
                }
                item(key = "quick_entry") {
                    QuickEntryRow(
                        itemTitle = vm.itemTitle,
                        itemAmount = vm.itemAmount,
                        errorMessage = entryError,
                        titleFocusRequester = itemFocusRequester,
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
                }
                item(key = "search_bar") {
                    SearchAndMonthBar(
                        searchQuery = ui.searchQuery,
                        onSearchChange = vm::onSearchChange,
                        selectedMonthKey = ui.selectedMonthKey,
                        availableMonths = ui.availableMonths,
                        onSelectMonth = vm::onSelectMonthKey
                    )
                }
                ui.activeBannerInfo?.let { (label, totals) ->
                    item(key = "filter_banner") {
                        ActiveFilterBanner(label = label, totals = totals, onClear = vm::clearAllFilters)
                    }
                }
                item(key = "category_filters") {
                    CategoryFilterRow(selectedFilter = ui.selectedFilter, onSelectFilter = vm::onSelectFilter)
                }
            }
        }

        if (showSummaryDialog) {
            CategorySummaryDialog(expenses = ui.expenses, initialMonthKey = ui.selectedMonthKey) { showSummaryDialog = false }
        }
        if (showWhatsNewDialog) {
            WhatsNewDialog(versionTag = VERSION_TAG, notes = whatsNewNotes) {
                prefs.edit().putString(KEY_LAST_SEEN_WHATS_NEW_VER, VERSION_TAG).apply()
                showWhatsNewDialog = false
                if (shouldQueueTutorial) { showTutorialDialog = true; shouldQueueTutorial = false }
            }
        }
        if (showTutorialDialog) {
            TutorialDialog(versionTag = VERSION_TAG) {
                prefs.edit().putString(KEY_LAST_SEEN_TUTORIAL_VER, VERSION_TAG).apply()
                showTutorialDialog = false
            }
        }
        pendingExpense?.let { (title, amount) ->
            CategoryPickerDialog(title, amount, { pendingExpense = null }) { cat, rememberChoice ->
                vm.commitExpense(title, amount, cat, rememberChoice)
                pendingExpense = null
            }
        }
        if (showCashDialog) {
            AddCashDialog({ showCashDialog = false }) { label, added, ts ->
                vm.addCash(label, added, ts)
                showCashDialog = false
            }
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
                    scope.launch {
                        val res = snackbarHostState.showSnackbar("Deleted \"${target.title}\"", actionLabel = "Undo", duration = SnackbarDuration.Short)
                        if (res == SnackbarResult.ActionPerformed) vm.undoLastDelete()
                    }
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
        pendingCsvImport?.let { csv ->
            CsvImportConfirmDialog(
                payload = csv,
                onConfirm = {
                    vm.importCsv(csv) { added, skipped ->
                        val msg = when {
                            added == 0 -> "No new rows imported ($skipped duplicates skipped)."
                            skipped > 0 -> "Imported $added CSV logs ($skipped duplicates skipped)."
                            else -> "Imported $added CSV logs!"
                        }
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                    pendingCsvImport = null
                },
                onDismiss = { pendingCsvImport = null }
            )
        }
        if (showRulesDialog) CustomRulesDialog(ui.customRules, vm::deleteCustomRule) { showRulesDialog = false }
        if (showBudgetsDialog) {
            CategoryBudgetsDialog(ui.categoryBudgets, ui.categorySpentThisMonth, vm::saveCategoryBudget) { showBudgetsDialog = false }
        }
        if (showBillsDialog) {
            RecurringBillsDialog(ui.recurringBills, vm::addRecurringBill, vm::updateRecurringBill, vm::toggleRecurringBill, vm::deleteRecurringBill) { showBillsDialog = false }
        }
        if (showSettingsDialog) {
            SettingsDialog(
                isDarkMode = ui.isDarkMode,
                dailyDeduction = ui.dailyDeduction,
                monthlyBudget = ui.monthlyBudget,
                customRulesCount = ui.customRules.size,
                categoryBudgetsCount = ui.categoryBudgets.size,
                recurringBillsCount = ui.recurringBills.size,
                selectedDateKey = ui.selectedDateKey,
                expenses = ui.expenses,
                onToggleDarkMode = vm::toggleDarkMode,
                onSaveDailyDeduction = vm::saveDailyDeduction,
                onSaveMonthlyBudget = vm::saveMonthlyBudget,
                onOpenCategoryBudgets = { showSettingsDialog = false; showBudgetsDialog = true },
                onOpenRecurringBills = { showSettingsDialog = false; showBillsDialog = true },
                onOpenCustomRules = { showSettingsDialog = false; showRulesDialog = true },
                onSelectDateKey = vm::onSelectDateKey,
                onOpenTutorial = { showSettingsDialog = false; showTutorialDialog = true },
                onShowWhatsNew = { showSettingsDialog = false; showWhatsNewDialog = true },
                onBackupJson = { showSettingsDialog = false; backupActions.launchBackupJson() },
                onRestoreJson = { showSettingsDialog = false; backupActions.launchRestoreJson() },
                onExportCsv = { showSettingsDialog = false; backupActions.launchExportCsv() },
                onImportCsv = { showSettingsDialog = false; backupActions.launchImportCsv() },
                onShareLogs = { shareExpenseLogs(context, ui.totalBalance, ui.filteredExpenses, ui.activeBannerInfo?.first) },
                onCheckUpdate = { onResult ->
                    scope.launch {
                        UpdateManager.checkForUpdate(VERSION_TAG)
                            .onSuccess { rel -> onResult(if (rel != null) UpdateResult.Available(rel.tagName, rel.apkUrl) else UpdateResult.UpToDate) }
                            .onFailure { err -> onResult(UpdateResult.Error(err.message ?: "Update check failed")) }
                    }
                },
                onResetAll = {
                    vm.resetAll()
                    showSettingsDialog = false
                    scope.launch { snackbarHostState.showSnackbar("Data reset. Auto-snapshot saved in Backups.") }
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}
