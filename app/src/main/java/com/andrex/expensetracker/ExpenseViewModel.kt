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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

class ExpenseViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val db = ExpenseDatabase.getInstance(application)
    private val expenseDao = db.expenseDao()
    private val metaDao = db.ledgerMetaDao()
    private val budgetDao = db.categoryBudgetDao()
    private val billDao = db.recurringBillDao()

    var itemTitle by mutableStateOf("")
        private set
    var itemAmount by mutableStateOf("")
        private set

    private val _rules = MutableStateFlow(loadCustomRules(prefs))
    private val _filter = MutableStateFlow(FilterState())
    private val _dayTick = MutableStateFlow(LocalDate.now().toString())
    private var lastDeleted: ExpenseLog? = null
    @Volatile
    private var lastMaintenanceDay: String? = null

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
    internal val uiState: StateFlow<TrackerUiState> = combine(
        dataFlow,
        combine(_filter, _dayTick) { f, _ -> f }
    ) { packed, filter ->
        val list = packed[0] as List<ExpenseLog>
        val meta = packed[1] as LedgerMetaEntity
        val catBudgets = packed[2] as Map<String, Double>
        val bills = packed[3] as List<RecurringBill>
        val rules = packed[4] as Map<String, String>
        buildTrackerUiState(
            list = list,
            isDarkMode = meta.isDarkMode,
            totalBalance = meta.totalBalance,
            dailyDeduction = meta.dailyDeduction,
            monthlyBudget = meta.monthlyBudget,
            catBudgets = catBudgets,
            bills = bills,
            rules = rules,
            filter = filter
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
        refreshMaintenanceIfNeeded()
    }

    fun refreshMaintenanceIfNeeded() {
        val todayStr = LocalDate.now().toString()
        _dayTick.value = todayStr
        if (lastMaintenanceDay == todayStr) return
        viewModelScope.launch(Dispatchers.IO) {
            if (lastMaintenanceDay != LocalDate.now().toString()) {
                LedgerMaintenance.initializeAndProcessDue(getApplication(), prefs, db)
                lastMaintenanceDay = LocalDate.now().toString()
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
    fun clearAllFilters() { _filter.value = FilterState() }

    fun commitExpense(title: String, amount: Double, category: String, rememberRule: Boolean, timestamp: Long = System.currentTimeMillis()) {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        val safeCategory = sanitizeCategory(category)
        if (cleanTitle.isEmpty() || !amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return

        val entry = ExpenseLog(nextPositiveId(), cleanTitle, amount, safeCategory, timestamp, false)
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                db.withTransaction {
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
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
        val entry = ExpenseLog(nextPositiveId(), cleanLabel, amount, "Cash In", timestamp, true)
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                db.withTransaction {
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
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
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                var changed = false
                db.withTransaction {
                    val existing = expenseDao.getByIdBlocking(target.id) ?: return@withTransaction
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                    val diff = if (existing.isIncome) newAmount - existing.amount else existing.amount - newAmount
                    val edited = existing.copy(
                        title = cleanTitle,
                        amount = newAmount,
                        category = if (existing.isIncome) "Cash In" else sanitizeCategory(newCategory),
                        timestamp = newTimestamp
                    )
                    expenseDao.update(edited)
                    metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + diff))
                    changed = true
                }
                if (changed) MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun deleteEntry(target: ExpenseLog) {
        lastDeleted = target
        val delta = if (target.isIncome) -target.amount else target.amount
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                var deleted = false
                db.withTransaction {
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                    if (expenseDao.deleteById(target.id) > 0) {
                        metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + delta))
                        deleted = true
                    }
                }
                if (deleted) MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun undoLastDelete() {
        val target = lastDeleted ?: return
        lastDeleted = null
        val delta = if (target.isIncome) target.amount else -target.amount
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                var restored = false
                db.withTransaction {
                    if (expenseDao.getByIdBlocking(target.id) == null) {
                        val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                        expenseDao.insert(target.toEntity())
                        metaDao.upsert(cur.copy(totalBalance = cur.totalBalance + delta))
                        restored = true
                    }
                }
                if (restored) MoxieWidgetProvider.refreshAll(getApplication())
            }
        }
    }

    fun toggleDarkMode(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                db.withTransaction {
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                    metaDao.upsert(cur.copy(isDarkMode = enabled))
                }
                prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
            }
        }
    }

    fun saveDailyDeduction(value: Double) {
        if (!value.isFinite() || value < 0.0 || value > MAX_AMOUNT_VALUE) return
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                db.withTransaction {
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                    metaDao.upsert(cur.copy(dailyDeduction = value, lastDeductDay = LocalDate.now().toString()))
                }
            }
        }
    }

    fun saveMonthlyBudget(value: Double) {
        if (!value.isFinite() || value < 0.0 || value > MAX_AMOUNT_VALUE) return
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                db.withTransaction {
                    val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                    metaDao.upsert(cur.copy(monthlyBudget = value))
                }
            }
        }
    }

    fun saveCategoryBudget(category: String, limit: Double) {
        if (!limit.isFinite() || limit > MAX_AMOUNT_VALUE) return
        val safeCat = sanitizeCategory(category)
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                if (limit > 0.0) {
                    budgetDao.upsert(CategoryBudgetEntity(safeCat, limit))
                } else {
                    budgetDao.deleteByCategory(safeCat)
                }
            }
        }
    }

    fun addRecurringBill(
        title: String,
        amount: Double,
        category: String,
        frequency: RecurringFrequency,
        firstDueEpochDay: Long,
        durationMonths: Int = 0,
        autoListMonthly: Boolean = true
    ) {
        val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
        if (cleanTitle.isEmpty() || !amount.isFinite() || amount <= 0.0 || amount > MAX_AMOUNT_VALUE) return
        val safeDuration = durationMonths.coerceIn(0, MAX_BILL_DURATION_MONTHS)
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                billDao.upsert(
                    RecurringBillEntity(0L, cleanTitle, amount, sanitizeCategory(category), frequency.name, firstDueEpochDay, true, safeDuration, 0, autoListMonthly, firstDueEpochDay)
                )
                LedgerMaintenance.initializeAndProcessDueLocked(getApplication(), prefs, db)
            }
        }
    }

    internal fun updateRecurringBill(bill: RecurringBill) {
        val cleanTitle = bill.title.trim().take(MAX_TITLE_LENGTH)
        if (cleanTitle.isEmpty() || !bill.amount.isFinite() || bill.amount <= 0.0 || bill.amount > MAX_AMOUNT_VALUE) return
        val safeDuration = bill.durationMonths.coerceIn(0, MAX_BILL_DURATION_MONTHS)
        val anchor = resolvedAnchorDay(bill.anchorEpochDay, bill.nextDueEpochDay)
        val completed = isBillCompleted(bill.frequency, anchor, bill.nextDueEpochDay, safeDuration, bill.paidCount)
        val sanitized = bill.copy(title = cleanTitle, category = sanitizeCategory(bill.category), durationMonths = safeDuration, enabled = bill.enabled && !completed, anchorEpochDay = anchor)
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                billDao.upsert(sanitized.toEntity())
                if (sanitized.enabled) LedgerMaintenance.initializeAndProcessDueLocked(getApplication(), prefs, db)
            }
        }
    }

    internal fun toggleRecurringBill(bill: RecurringBill, enabled: Boolean) {
        if (enabled && isBillCompleted(bill)) return
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                val anchor = resolvedAnchorDay(bill.anchorEpochDay, bill.nextDueEpochDay)
                var targetDay = bill.nextDueEpochDay
                val todayEpoch = LocalDate.now().toEpochDay()
                if (enabled && targetDay < todayEpoch) {
                    while (targetDay < todayEpoch) targetDay = nextDueEpochDay(anchor, targetDay, bill.frequency)
                }
                val stillActive = enabled && !isBillCompleted(bill.frequency, anchor, targetDay, bill.durationMonths, bill.paidCount)
                billDao.upsert(bill.copy(enabled = stillActive, nextDueEpochDay = targetDay, anchorEpochDay = anchor).toEntity())
                if (stillActive && targetDay == todayEpoch) LedgerMaintenance.initializeAndProcessDueLocked(getApplication(), prefs, db)
            }
        }
    }

    fun deleteRecurringBill(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock { billDao.deleteById(id) }
        }
    }

    fun deleteCustomRule(keyword: String) {
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock { saveRules(_rules.updateAndGet { it - keyword }) }
        }
    }

    internal fun importCsv(payload: CsvImportPayload, onResult: (Int, Int) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val (added, skipped) = LedgerMaintenance.ledgerMutex.withLock {
                LedgerMaintenance.importCsvDeduped(getApplication(), prefs, db, payload)
            }
            withContext(Dispatchers.Main) { onResult(added, skipped) }
        }
    }

    internal fun restoreBackup(payload: BackupPayload) {
        lastDeleted = null
        _filter.value = FilterState()
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                LedgerMaintenance.restoreFromPayload(getApplication(), db, cur, _rules.value, payload)
                _rules.value = payload.customRules
                saveRules(payload.customRules)
                LedgerMaintenance.initializeAndProcessDueLocked(getApplication(), prefs, db)
                lastMaintenanceDay = LocalDate.now().toString()
            }
        }
    }

    fun resetAll() {
        lastDeleted = null
        _filter.value = FilterState()
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            LedgerMaintenance.ledgerMutex.withLock {
                val cur = LedgerMaintenance.ensureSeededMetaLocked(prefs, db)
                LedgerMaintenance.resetLedger(getApplication(), db, cur, _rules.value)
                _rules.value = emptyMap()
                saveRules(emptyMap())
                lastMaintenanceDay = LocalDate.now().toString()
            }
        }
    }

    private fun saveRules(rules: Map<String, String>) {
        val obj = JSONObject()
        rules.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_CUSTOM_RULES_JSON, obj.toString()).commit()
    }
}
