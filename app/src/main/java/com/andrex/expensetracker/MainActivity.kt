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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    var expenses by remember { mutableStateOf(loadExpenses(prefs)) }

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
        persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)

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

    val selectedDateTotals = remember(expenses, selectedDateKey) {
        val activeKey = selectedDateKey ?: return@remember null
        val dayLogs = expenses.filter { toDateKey(it.timestamp) == activeKey }
        val spent = dayLogs.filter { !it.isIncome }.sumOf { it.amount }
        val added = dayLogs.filter { it.isIncome }.sumOf { it.amount }
        spent to added
    }

    val periodTotals = remember(expenses) { computePeriodTotals(expenses) }

    fun commitExpense(title: String, amount: Double, category: String, rememberRule: Boolean) {
        if (rememberRule) {
            customRules = customRules + (title.lowercase(Locale.US) to category)
        }
        val entry = ExpenseLog(
            id = System.nanoTime(),
            title = title,
            amount = amount,
            category = category,
            timestamp = System.currentTimeMillis(),
            isIncome = false
        )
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
                            if (detected != null) {
                                commitExpense(cleanTitle, parsed, detected, false)
                            } else {
                                pendingExpense = cleanTitle to parsed
                            }
                        }
                    }
                )

                selectedDateKey?.let { activeKey ->
                    DateFilterBanner(
                        activeKey = activeKey,
                        totals = selectedDateTotals ?: (0.0 to 0.0),
                        onClear = { selectedDateKey = null }
                    )
                }

                CategoryFilterRow(
                    selectedFilter = selectedFilter,
                    onSelectFilter = { selectedFilter = it }
                )

                ExpenseLogsList(
                    filteredExpenses = filteredExpenses,
                    selectedDateKey = selectedDateKey,
                    onEditClick = { editingLog = it }
                )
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
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                    editingLog = null
                },
                onDeleteEntry = {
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
                selectedDateKey = selectedDateKey,
                expenses = expenses,
                onToggleDarkMode = { enabled ->
                    isDarkMode = enabled
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                },
                onSaveDailyDeduction = { newDaily ->
                    dailyDeduction = newDaily
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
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
                        UpdateManager.checkForUpdate(VERSION_TAG)
                            .onSuccess { release ->
                                if (release != null) {
                                    onResult(UpdateResult.Available(release.tagName, release.apkUrl))
                                } else {
                                    onResult(UpdateResult.UpToDate)
                                }
                            }
                            .onFailure { err ->
                                onResult(UpdateResult.Error(err.message ?: "Update check failed"))
                            }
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
                        .apply()
                    persistState(prefs, totalBalance, dailyDeduction, isDarkMode, expenses, customRules)
                    showSettingsDialog = false
                },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}

private fun detectCategory(title: String, customRules: Map<String, String>): String? {
    val clean = title.trim().lowercase(Locale.US)
    customRules[clean]?.let { return it }

    val keywordMap = mapOf(
        "Food" to listOf(
            "food", "lunch", "dinner", "breakfast", "snack", "coffee", "kape",
            "milk tea", "milktea", "rice", "ulam", "bread", "jollibee", "mcdo",
            "chowking", "mang inasal", "water", "tubig", "burger", "pizza", "merienda"
        ),
        "Fare" to listOf(
            "fare", "pamasahe", "jeep", "jeepney", "tricycle", "trike", "bus",
            "van", "grab", "angkas", "maxim", "gas", "gasoline", "fuel", "motor",
            "parking", "toll"
        ),
        "Bills" to listOf(
            "bill", "electric", "electricity", "kuryente", "cotelco", "water bill",
            "internet", "wifi", "pldt", "globe", "converge", "rent", "boarding", "tuition"
        ),
        "Shopping" to listOf(
            "shop", "shopee", "lazada", "tiktok", "clothes", "shirt", "shoes",
            "grocery", "soap", "shampoo", "mall", "gaisano", "kcc", "sm"
        ),
        "Load" to listOf(
            "load", "promo", "data", "gcash", "maya", "smart", "tnt", "tm",
            "dito", "topup", "top up", "diamond", "dias"
        )
    )

    for ((category, keywords) in keywordMap) {
        if (keywords.any { kw -> clean.contains(kw) }) {
            return category
        }
    }
    return null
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
    val todayKey = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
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
        val arr = org.json.JSONArray(raw)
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
        val obj = org.json.JSONObject(raw)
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
    val arr = org.json.JSONArray()
    expenses.forEach { item ->
        arr.put(
            org.json.JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("amount", item.amount)
                put("category", item.category)
                put("timestamp", item.timestamp)
                put("isIncome", item.isIncome)
            }
        )
    }
    val rulesObj = org.json.JSONObject()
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
    return java.text.SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(java.util.Date(millis))
}
