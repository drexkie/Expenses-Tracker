package com.andrex.expensetracker

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

private data class MetaState(
    val isDarkMode: Boolean,
    val totalBalance: Double,
    val dailyDeduction: Double,
    val monthlyBudget: Double,
    val customRules: Map<String, String>
)

private data class FilterState(
    val searchQuery: String = "",
    val selectedFilter: String = "All",
    val selectedDateKey: String? = null,
    val selectedMonthKey: String? = null
)

class ExpenseViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val db = ExpenseDatabase.getInstance(application)
    private val dao = db.expenseDao()
    private val writeMutex = Mutex()

    var itemTitle by mutableStateOf("")
        private set
    var itemAmount by mutableStateOf("")
        private set

    private val _meta = MutableStateFlow(
        MetaState(
            isDarkMode = prefs.getBoolean(KEY_DARK_MODE, true),
            totalBalance = readSafeDouble(prefs, KEY_BALANCE, 0.0),
            dailyDeduction = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0),
            monthlyBudget = readSafeDouble(prefs, KEY_MONTHLY_BUDGET, 0.0).coerceAtLeast(0.0),
            customRules = loadCustomRules(prefs)
        )
    )
    private val _filter = MutableStateFlow(FilterState())

    private val expensesFlow = dao.observeAll().map { rows -> rows.map { it.toExpenseLog() } }

    internal val uiState: StateFlow<TrackerUiState> = combine(expensesFlow, _meta, _filter) { list, meta, filter ->
        val q = filter.searchQuery.trim().lowercase(Locale.US)
        val filtered = list.filter { entry ->
            val matchesDate = filter.selectedDateKey == null || toDateKey(entry.timestamp) == filter.selectedDateKey
            val matchesMonth = filter.selectedMonthKey == null || toMonthKey(entry.timestamp) == filter.selectedMonthKey
            val matchesCat = filter.selectedFilter == "All" || (!entry.isIncome && entry.category == filter.selectedFilter)
            val matchesSearch = q.isEmpty() ||
                entry.title.lowercase(Locale.US).contains(q) ||
                entry.category.lowercase(Locale.US).contains(q)
            matchesDate && matchesMonth && matchesCat && matchesSearch
        }
        val banner = when {
            filter.selectedDateKey != null -> {
                val logs = list.filter { toDateKey(it.timestamp) == filter.selectedDateKey }
                "Date Filter: ${formatDisplayDateKey(filter.selectedDateKey)}" to
                    (logs.filter { !it.isIncome }.sumOf { it.amount } to logs.filter { it.isIncome }.sumOf { it.amount })
            }
            filter.selectedMonthKey != null -> {
                val logs = list.filter { toMonthKey(it.timestamp) == filter.selectedMonthKey }
                "Month Filter: ${formatDisplayMonthKey(filter.selectedMonthKey)}" to
                    (logs.filter { !it.isIncome }.sumOf { it.amount } to logs.filter { it.isIncome }.sumOf { it.amount })
            }
            else -> null
        }
        val emptyMsg = when {
            filter.searchQuery.isNotBlank() -> "No logs matching \"${filter.searchQuery.trim()}\"."
            filter.selectedDateKey != null -> "No logs recorded on ${formatDisplayDateKey(filter.selectedDateKey)}."
            filter.selectedMonthKey != null -> "No logs recorded in ${formatDisplayMonthKey(filter.selectedMonthKey)}."
            filter.selectedFilter != "All" -> "No ${filter.selectedFilter} expenses found."
            else -> "No logs yet. Add your first expense above."
        }
        TrackerUiState(
            isDarkMode = meta.isDarkMode,
            totalBalance = meta.totalBalance,
            dailyDeduction = meta.dailyDeduction,
            monthlyBudget = meta.monthlyBudget,
            customRules = meta.customRules,
            expenses = list,
            filteredExpenses = filtered,
            availableMonths = availableMonthKeys(list),
            periodTotals = computePeriodTotals(list),
            monthSpent = computeMonthSpent(list),
            activeBannerInfo = banner,
            emptyMessage = emptyMsg,
            searchQuery = filter.searchQuery,
            selectedFilter = filter.selectedFilter,
            selectedDateKey = filter.selectedDateKey,
            selectedMonthKey = filter.selectedMonthKey
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TrackerUiState(
            isDarkMode = _meta.value.isDarkMode,
            totalBalance = _meta.value.totalBalance,
            dailyDeduction = _meta.value.dailyDeduction,
            monthlyBudget = _meta.value.monthlyBudget,
            customRules = _meta.value.customRules
        )
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                if (!prefs.getBoolean(KEY_MIGRATED_ROOM, false)) {
                    val legacy = loadExpenses(prefs)
                    if (legacy.isNotEmpty()) dao.insertAllIgnore(legacy.map { it.toEntity() })
                    prefs.edit().putBoolean(KEY_MIGRATED_ROOM, true).apply()
                }
                val (totalDeducted, missedEntries) = buildMissedDailyDeductions(prefs, _meta.value.dailyDeduction)
                if (missedEntries.isNotEmpty()) {
                    db.withTransaction { dao.insertAllIgnore(missedEntries.map { it.toEntity() }) }
                    val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance - totalDeducted) }
                    saveMeta(updated, LocalDate.now().toString())
                } else {
                    prefs.edit().putString(KEY_LAST_DEDUCT_DAY, LocalDate.now().toString()).apply()
                }
            }
        }
    }

    fun onTitleChange(value: String) { itemTitle = value.take(MAX_TITLE_LENGTH) }
    fun onAmountChange(value: String) { itemAmount = value }
    fun onSearchChange(value: String) { _filter.update { it.copy(searchQuery = value) } }
    fun onSelectFilter(category: String) { _filter.update { it.copy(selectedFilter = category) } }
    fun onSelectDateKey(key: String?) {
        _filter.update { it.copy(selectedDateKey = key, selectedMonthKey = if (key != null) null else it.selectedMonthKey) }
    }
    fun onSelectMonthKey(key: String?) {
        _filter.update { it.copy(selectedMonthKey = key, selectedDateKey = if (key != null) null else it.selectedDateKey) }
    }
    fun clearDateAndMonthFilters() {
        _filter.update { it.copy(selectedDateKey = null, selectedMonthKey = null) }
    }

    fun commitExpense(
        title: String,
        amount: Double,
        category: String,
        rememberRule: Boolean,
        timestamp: Long = System.currentTimeMillis()
    ) {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        val safeCategory = sanitizeCategory(category)
        if (cleanTitle.isEmpty() || !amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return

        val entry = ExpenseLog(System.nanoTime(), cleanTitle, amount, safeCategory, timestamp, false)
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                dao.insert(entry.toEntity())
                val updated = _meta.updateAndGet { cur ->
                    val rules = if (rememberRule) cur.customRules + (cleanTitle.lowercase(Locale.US) to safeCategory) else cur.customRules
                    cur.copy(totalBalance = cur.totalBalance - amount, customRules = rules)
                }
                saveMeta(updated)
            }
        }
    }

    fun addCash(label: String, amount: Double, timestamp: Long = System.currentTimeMillis()) {
        val cleanLabel = label.trim().take(MAX_TITLE_LENGTH).ifEmpty { "Cash Added" }
        if (!amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return

        val entry = ExpenseLog(System.nanoTime(), cleanLabel, amount, "Cash In", timestamp, true)
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                dao.insert(entry.toEntity())
                val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance + amount) }
                saveMeta(updated)
            }
        }
    }

    fun editEntry(target: ExpenseLog, newTitle: String, newAmount: Double, newCategory: String, newTimestamp: Long) {
        val cleanTitle = newTitle.trim().take(MAX_TITLE_LENGTH)
        if (cleanTitle.isEmpty() || !newAmount.isFinite() || newAmount <= 0.0 || newAmount > MAX_AMOUNT_VALUE) return

        val diff = if (target.isIncome) newAmount - target.amount else target.amount - newAmount
        val edited = target.copy(
            title = cleanTitle,
            amount = newAmount,
            category = if (target.isIncome) "Cash In" else sanitizeCategory(newCategory),
            timestamp = newTimestamp
        )
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                dao.update(edited.toEntity())
                val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance + diff) }
                saveMeta(updated)
            }
        }
    }

    fun deleteEntry(target: ExpenseLog) {
        val delta = if (target.isIncome) -target.amount else target.amount
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                dao.deleteById(target.id)
                val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance + delta) }
                saveMeta(updated)
            }
        }
    }

    fun toggleDarkMode(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val updated = _meta.updateAndGet { it.copy(isDarkMode = enabled) }
                saveMeta(updated)
            }
        }
    }

    fun saveDailyDeduction(value: Double) {
        val safeVal = value.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val updated = _meta.updateAndGet { it.copy(dailyDeduction = safeVal) }
                saveMeta(updated, LocalDate.now().toString())
            }
        }
    }

    fun saveMonthlyBudget(value: Double) {
        val safeVal = value.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val updated = _meta.updateAndGet { it.copy(monthlyBudget = safeVal) }
                saveMeta(updated)
            }
        }
    }

    fun deleteCustomRule(keyword: String) {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val updated = _meta.updateAndGet { it.copy(customRules = it.customRules - keyword) }
                saveMeta(updated)
            }
        }
    }

    internal fun restoreBackup(payload: BackupPayload) {
        _filter.value = FilterState()
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    dao.deleteAll()
                    if (payload.expenses.isNotEmpty()) dao.insertAllReplace(payload.expenses.map { it.toEntity() })
                }
                val updated = _meta.updateAndGet {
                    it.copy(
                        totalBalance = payload.balance,
                        dailyDeduction = payload.dailyDeduction,
                        monthlyBudget = payload.monthlyBudget,
                        customRules = payload.customRules
                    )
                }
                saveMeta(updated, LocalDate.now().toString())
            }
        }
    }

    fun resetAll() {
        _filter.value = FilterState()
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                dao.deleteAll()
                val updated = _meta.updateAndGet {
                    it.copy(totalBalance = 0.0, dailyDeduction = 0.0, monthlyBudget = 0.0, customRules = emptyMap())
                }
                saveMeta(updated, LocalDate.now().toString())
            }
        }
    }

    private fun saveMeta(meta: MetaState, deductDay: String? = null) {
        val rulesObj = JSONObject()
        meta.customRules.forEach { (k, v) -> rulesObj.put(k, v) }
        val editor = prefs.edit()
            .putLong(KEY_BALANCE, meta.totalBalance.toBits())
            .putLong(KEY_DAILY_DEDUCTION, meta.dailyDeduction.toBits())
            .putLong(KEY_MONTHLY_BUDGET, meta.monthlyBudget.toBits())
            .putBoolean(KEY_DARK_MODE, meta.isDarkMode)
            .putString(KEY_CUSTOM_RULES_JSON, rulesObj.toString())
        if (deductDay != null) editor.putString(KEY_LAST_DEDUCT_DAY, deductDay)
        editor.commit()
    }
}
