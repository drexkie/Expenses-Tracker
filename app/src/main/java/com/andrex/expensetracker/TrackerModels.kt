package com.andrex.expensetracker

internal const val PREFS_NAME = "expense_tracker_prefs"
internal const val KEY_BALANCE = "total_balance"
internal const val KEY_DAILY_DEDUCTION = "daily_deduction"
internal const val KEY_MONTHLY_BUDGET = "monthly_budget"
internal const val KEY_DARK_MODE = "dark_mode"
internal const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
internal const val KEY_CUSTOM_RULES_JSON = "custom_category_rules_json"
internal const val KEY_EXPENSES_JSON = "expenses_json"
internal const val KEY_LAST_SEEN_WHATS_NEW_VER = "last_seen_whats_new_ver"
internal const val KEY_LAST_SEEN_TUTORIAL_VER = "last_seen_tutorial_ver"
internal const val ACTION_ADD_EXPENSE = "com.andrex.expensetracker.ACTION_ADD_EXPENSE"
internal const val ACTION_ADD_CASH = "com.andrex.expensetracker.ACTION_ADD_CASH"

internal const val MAX_TITLE_LENGTH = 120
internal const val MAX_AMOUNT_VALUE = 999_999_999.99
internal const val MAX_BACKUP_BYTES = 10 * 1024 * 1024L
internal const val MAX_BILL_DURATION_MONTHS = 600

internal val AMOUNT_INPUT_REGEX = Regex("^\\d*\\.?\\d{0,2}$")
internal val DURATION_INPUT_REGEX = Regex("^\\d{0,3}$")
internal val VERSION_TAG = "v${BuildConfig.VERSION_NAME}"
internal val APP_VERSION = "$VERSION_TAG (Build ${BuildConfig.VERSION_CODE})"
internal const val REPO_RELEASES_URL = "https://github.com/drexkie/Expenses-Tracker/releases/latest"
internal val CATEGORIES = listOf("Food", "Fare", "Bills", "Shopping", "Load", "Others")

enum class RecurringFrequency(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly")
}

data class ExpenseLog(
    val id: Long,
    val title: String,
    val amount: Double,
    val category: String,
    val timestamp: Long,
    val isIncome: Boolean = false
)

internal data class RecurringBill(
    val id: Long,
    val title: String,
    val amount: Double,
    val category: String,
    val frequency: RecurringFrequency,
    val nextDueEpochDay: Long,
    val enabled: Boolean = true,
    val durationMonths: Int = 0,
    val paidCount: Int = 0,
    val autoListMonthly: Boolean = true,
    val anchorEpochDay: Long = nextDueEpochDay
)

internal data class UpcomingBillOccurrence(
    val cycleNumber: Int,
    val epochDay: Long
)

internal data class MonthTrendPoint(
    val monthKey: String,
    val label: String,
    val spent: Double,
    val added: Double
)

internal data class BackupPayload(
    val balance: Double,
    val dailyDeduction: Double,
    val monthlyBudget: Double,
    val expenses: List<ExpenseLog>,
    val customRules: Map<String, String>,
    val categoryBudgets: Map<String, Double> = emptyMap(),
    val recurringBills: List<RecurringBill> = emptyList()
)

internal data class CsvImportPayload(
    val fileName: String,
    val entries: List<ExpenseLog>,
    val netBalanceDelta: Double
)

internal sealed class UpdateResult {
    data object UpToDate : UpdateResult()
    data class Available(val tag: String, val apkUrl: String) : UpdateResult()
    data class Error(val message: String) : UpdateResult()
}

internal data class FilterState(
    val searchQuery: String = "",
    val selectedFilter: String = "All",
    val selectedDateKey: String? = null,
    val selectedMonthKey: String? = null
)

internal data class TrackerUiState(
    val isDarkMode: Boolean = true,
    val totalBalance: Double = 0.0,
    val dailyDeduction: Double = 0.0,
    val monthlyBudget: Double = 0.0,
    val categoryBudgets: Map<String, Double> = emptyMap(),
    val categorySpentThisMonth: Map<String, Double> = emptyMap(),
    val recurringBills: List<RecurringBill> = emptyList(),
    val customRules: Map<String, String> = emptyMap(),
    val expenses: List<ExpenseLog> = emptyList(),
    val filteredExpenses: List<ExpenseLog> = emptyList(),
    val availableMonths: List<String> = emptyList(),
    val periodTotals: Triple<Double, Double, Double> = Triple(0.0, 0.0, 0.0),
    val monthSpent: Double = 0.0,
    val activeBannerInfo: Pair<String, Pair<Double, Double>>? = null,
    val emptyMessage: String = "No logs yet. Add your first expense above.",
    val searchQuery: String = "",
    val selectedFilter: String = "All",
    val selectedDateKey: String? = null,
    val selectedMonthKey: String? = null
)
