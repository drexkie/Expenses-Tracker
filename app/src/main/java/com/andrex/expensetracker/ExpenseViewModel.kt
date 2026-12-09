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
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

private data class FilterState(
    val searchQuery: String = "",
    val selectedFilter: String = "All",
    val selectedDateKey: String? = null,
    val selectedMonthKey: String? = null
)

class ExpenseViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val db = ExpenseDatabase.getInstance(application)
    private val expenseDao = db.expenseDao()
    private val metaDao = db.ledgerMetaDao()
    private val budgetDao = db.categoryBudgetDao()
    private val billDao = db.recurringBillDao()
    private val writeMutex = Mutex()

    var itemTitle by mutableStateOf("")
        private set
    var itemAmount by mutableStateOf("")
        private set

    private val _rules = MutableStateFlow(loadCustomRules(prefs))
    private val _filter = MutableStateFlow(FilterState())
    private var lastDeleted: ExpenseLog? = null

    private val expensesFlow = expenseDao.observeAll().map { rows -> rows.map { it.toExpenseLog() } }
    private val metaFlow = metaDao.observeMeta().map {
        it ?: LedgerMetaEntity(
            totalBalance = readSafeDouble(prefs, KEY_BALANCE, 0.0),
            dailyDeduction = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0),
            monthlyBudget = readSafeDouble(prefs, KEY_MONTHLY_BUDGET, 0.0),
            isDarkMode = prefs.getBoolean(KEY_DARK_MODE, true)
        )
    }
    private val budgetsFlow = budgetDao.observeAll().map { list -> list.associate { it.category to it.limitAmount } }
    private val billsFlow = billDao.observeAll().map { list -> list.map { it.toModel() } }

    private val dataFlow = combine(expensesFlow, metaFlow, budgetsFlow, billsFlow, _rules) { list, meta, budgets, bills, rules ->
        listOf(list, meta, budgets, bills, rules)
    }

    @Suppress("UNCHECKED_CAST")
    internal val uiState: StateFlow<TrackerUiState> = combine(dataFlow, _filter) { packed, filter ->
        val list = packed[0] as List<ExpenseLog>
        val meta = packed[1] as LedgerMetaEntity
        val catBudgets = packed[2] as Map<String, Double>
        val bills = packed[3] as List<RecurringBill>
        val rules = packed[4] as Map<String, String>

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
            categoryBudgets = catBudgets,
            categorySpentThisMonth = computeCategorySpentThisMonth(list),
            recurringBills = bills,
            customRules = rules,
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
            isDarkMode = prefs.getBoolean(KEY_DARK_MODE, true),
            totalBalance = readSafeDouble(prefs, KEY_BALANCE, 0.0),
            customRules = _rules.value
        )
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                LedgerMaintenance.initializeAndProcessDue(getApplication(), prefs, db)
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
    fun clearDateAndMonthFilters() { _filter.update { it.copy(selectedDateKey = null, selectedMonthKey = null) } }

    fun commitExpense(title: String, amount: Double, category: String, rememberRule: Boolean, timestamp: Long = System.currentTimeMillis()) {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        val safeCategory = sanitizeCategory(category)
        if (cleanTitle.isEmpty() || !amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return

        val entry = ExpenseLog(System.nanoTime(), cleanTitle, amount, safeCategory, timestamp, false)
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    val cur = currentMeta()
                    expenseDao.insert(entry.toEntity())
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance - amount))
                }
                if (rememberRule) {
                    val updated = _rules.updateAndGet { it + (cleanTitle.lowercase(Locale.US) to safeCategory) }
                    saveRules(updated)
                }
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun addCash(label: String, amount: Double, timestamp: Long = System.currentTimeMillis()) {
        val cleanLabel = label.trim().take(MAX_TITLE_LENGTH).ifEmpty { "Cash Added" }
        if (!amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return
        val entry = ExpenseLog(System.nanoTime(), cleanLabel, amount, "Cash In", timestamp, true)
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    val cur = currentMeta()
                    expenseDao.insert(entry.toEntity())
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + amount))
                }
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun editEntry(target: ExpenseLog, newTitle: String, newAmount: Double, newCategory: String, newTimestamp: Long) {
        val cleanTitle = newTitle.trim().take(MAX_TITLE_LENGTH)
        if (cleanTitle.isEmpty() || !newAmount.isFinite() || newAmount <= 0.0 || newAmount > MAX_AMOUNT_VALUE) return
        val diff = if (target.isIncome) newAmount - target.amount else target.amount - newAmount
        val edited = target.copy(title = cleanTitle, amount = newAmount, category = if (target.isIncome) "Cash In" else sanitizeCategory(newCategory), timestamp = newTimestamp)
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    val cur = currentMeta()
                    expenseDao.update(edited.toEntity())
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + diff))
                }
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun deleteEntry(target: ExpenseLog) {
        lastDeleted = target
        val delta = if (target.isIncome) -target.amount else target.amount
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    val cur = currentMeta()
                    expenseDao.deleteById(target.id)
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + delta))
                }
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun undoLastDelete() {
        val target = lastDeleted ?: return
        lastDeleted = null
        val delta = if (target.isIncome) target.amount else -target.amount
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    val cur = currentMeta()
                    expenseDao.insert(target.toEntity())
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + delta))
                }
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun toggleDarkMode(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                metaDao.upsert(currentMeta().copy(isDarkMode = enabled))
                prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
            }
        }
    }

    fun saveDailyDeduction(value: Double) {
        val safeVal = value.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock { metaDao.upsert(currentMeta().copy(dailyDeduction = safeVal, lastDeductDay = LocalDate.now().toString())) }
        }
    }

    fun saveMonthlyBudget(value: Double) {
        val safeVal = value.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock { metaDao.upsert(currentMeta().copy(monthlyBudget = safeVal)) }
        }
    }

    fun saveCategoryBudget(category: String, limit: Double) {
        val safeCat = sanitizeCategory(category)
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                if (limit > 0.0 && limit.isFinite() && limit <= MAX_AMOUNT_VALUE) {
                    budgetDao.upsert(CategoryBudgetEntity(safeCat, limit))
                } else {
                    budgetDao.deleteByCategory(safeCat)
                }
            }
        }
    }

    fun addRecurringBill(title: String, amount: Double, category: String, frequency: RecurringFrequency) {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        if (cleanTitle.isEmpty() || !amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return
        val nextDue = advanceDueEpochDay(LocalDate.now().toEpochDay(), frequency)
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                billDao.upsert(RecurringBillEntity(0L, cleanTitle, amount, sanitizeCategory(category), frequency.name, nextDue, true))
            }
        }
    }

    internal fun toggleRecurringBill(bill: RecurringBill, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock { billDao.upsert(bill.copy(enabled = enabled).toEntity()) }
        }
    }

    fun deleteRecurringBill(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { writeMutex.withLock { billDao.deleteById(id) } }
    }

    fun deleteCustomRule(keyword: String) {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock { saveRules(_rules.updateAndGet { it - keyword }) }
        }
    }

    internal fun importCsv(payload: CsvImportPayload) {
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                db.withTransaction {
                    val cur = currentMeta()
                    expenseDao.insertAllIgnore(payload.entries.map { it.toEntity() })
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + payload.netBalanceDelta))
                }
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    internal fun restoreBackup(payload: BackupPayload) {
        _filter.value = FilterState()
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val cur = currentMeta()
                LedgerMaintenance.saveSnapshotBeforeOverwrite(getApplication(), "pre-restore", db, cur, _rules.value)
                db.withTransaction {
                    expenseDao.deleteAll()
                    if (payload.expenses.isNotEmpty()) expenseDao.insertAllReplace(payload.expenses.map { it.toEntity() })
                    budgetDao.deleteAll()
                    if (payload.categoryBudgets.isNotEmpty()) budgetDao.insertAll(payload.categoryBudgets.map { CategoryBudgetEntity(it.key, it.value) })
                    billDao.deleteAll()
                    if (payload.recurringBills.isNotEmpty()) billDao.insertAll(payload.recurringBills.map { it.toEntity() })
                    metaDao.upsert(cur.copy(totalBalance = payload.balance, dailyDeduction = payload.dailyDeduction, monthlyBudget = payload.monthlyBudget, lastDeductDay = LocalDate.now().toString()))
                }
                _rules.value = payload.customRules
                saveRules(payload.customRules)
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun resetAll() {
        _filter.value = FilterState()
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            writeMutex.withLock {
                val cur = currentMeta()
                LedgerMaintenance.saveSnapshotBeforeOverwrite(getApplication(), "pre-reset", db, cur, _rules.value)
                db.withTransaction {
                    expenseDao.deleteAll()
                    budgetDao.deleteAll()
                    billDao.deleteAll()
                    metaDao.upsert(cur.copy(totalBalance = 0.0, dailyDeduction = 0.0, monthlyBudget = 0.0, lastDeductDay = LocalDate.now().toString()))
                }
                _rules.value = emptyMap()
                saveRules(emptyMap())
                MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    private fun currentMeta(): LedgerMetaEntity = metaDao.getMetaBlocking() ?: LedgerMetaEntity(id = 1, seededFromPrefs = true)

    private fun saveRules(rules: Map<String, String>) {
        val obj = JSONObject()
        rules.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_CUSTOM_RULES_JSON, obj.toString()).commit()
    }
}
