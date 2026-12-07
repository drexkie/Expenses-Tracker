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
import org.json.JSONObject
import java.util.Locale

internal data class TrackerUiState(
    val isDarkMode: Boolean = true,
    val totalBalance: Double = 0.0,
    val dailyDeduction: Double = 0.0,
    val customRules: Map<String, String> = emptyMap(),
    val expenses: List<ExpenseLog> = emptyList(),
    val filteredExpenses: List<ExpenseLog> = emptyList(),
    val availableMonths: List<String> = emptyList(),
    val periodTotals: Triple<Double, Double, Double> = Triple(0.0, 0.0, 0.0),
    val activeBannerInfo: Pair<String, Pair<Double, Double>>? = null,
    val emptyMessage: String = "No logs yet. Add your first expense above.",
    val searchQuery: String = "",
    val selectedFilter: String = "All",
    val selectedDateKey: String? = null,
    val selectedMonthKey: String? = null
)

private data class MetaState(
    val isDarkMode: Boolean,
    val totalBalance: Double,
    val dailyDeduction: Double,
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

    var itemTitle by mutableStateOf("")
        private set
    var itemAmount by mutableStateOf("")
        private set

    private val _meta = MutableStateFlow(
        MetaState(
            isDarkMode = prefs.getBoolean(KEY_DARK_MODE, true),
            totalBalance = readSafeDouble(prefs, KEY_BALANCE, 0.0),
            dailyDeduction = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0),
            customRules = loadCustomRules(prefs)
        )
    )
    private val _filter = MutableStateFlow(FilterState())

    private val expensesFlow = dao.observeAll()
        .map { rows -> rows.map { it.toExpenseLog() } }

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
            customRules = meta.customRules,
            expenses = list,
            filteredExpenses = filtered,
            availableMonths = availableMonthKeys(list),
            periodTotals = computePeriodTotals(list),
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
            customRules = _meta.value.customRules
        )
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            if (!prefs.getBoolean(KEY_MIGRATED_ROOM, false)) {
                val legacy = loadExpenses(prefs)
                if (legacy.isNotEmpty()) {
                    dao.insertAllIgnore(legacy.map { it.toEntity() })
                }
                prefs.edit().putBoolean(KEY_MIGRATED_ROOM, true).apply()
            }
            val (updatedBal, missedEntries) = applyDailyDeductionIfNeeded(prefs, emptyList())
            if (missedEntries.isNotEmpty()) {
                dao.insertAllIgnore(missedEntries.map { it.toEntity() })
                val updated = _meta.updateAndGet { it.copy(totalBalance = updatedBal) }
                saveMeta(updated)
            }
        }
    }

    fun onTitleChange(value: String) { itemTitle = value }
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

    fun commitExpense(title: String, amount: Double, category: String, rememberRule: Boolean) {
        val entry = ExpenseLog(System.nanoTime(), title, amount, category, System.currentTimeMillis(), false)
        val updated = _meta.updateAndGet { cur ->
            val rules = if (rememberRule) cur.customRules + (title.lowercase(Locale.US) to category) else cur.customRules
            cur.copy(totalBalance = cur.totalBalance - amount, customRules = rules)
        }
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            dao.insert(entry.toEntity())
            saveMeta(updated)
        }
    }

    fun addCash(label: String, amount: Double) {
        val entry = ExpenseLog(System.nanoTime(), label, amount, "Cash In", System.currentTimeMillis(), true)
        val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance + amount) }
        viewModelScope.launch(Dispatchers.IO) {
            dao.insert(entry.toEntity())
            saveMeta(updated)
        }
    }

    fun editEntry(target: ExpenseLog, newTitle: String, newAmount: Double, newCategory: String) {
        val diff = if (target.isIncome) newAmount - target.amount else target.amount - newAmount
        val edited = target.copy(
            title = newTitle,
            amount = newAmount,
            category = if (target.isIncome) "Cash In" else newCategory
        )
        val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance + diff) }
        viewModelScope.launch(Dispatchers.IO) {
            dao.update(edited.toEntity())
            saveMeta(updated)
        }
    }

    fun deleteEntry(target: ExpenseLog) {
        val delta = if (target.isIncome) -target.amount else target.amount
        val updated = _meta.updateAndGet { it.copy(totalBalance = it.totalBalance + delta) }
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteById(target.id)
            saveMeta(updated)
        }
    }

    fun toggleDarkMode(enabled: Boolean) {
        val updated = _meta.updateAndGet { it.copy(isDarkMode = enabled) }
        viewModelScope.launch(Dispatchers.IO) { saveMeta(updated) }
    }

    fun saveDailyDeduction(value: Double) {
        val updated = _meta.updateAndGet { it.copy(dailyDeduction = value) }
        viewModelScope.launch(Dispatchers.IO) { saveMeta(updated) }
    }

    internal fun restoreBackup(payload: BackupPayload) {
        val updated = _meta.updateAndGet {
            it.copy(
                totalBalance = payload.balance,
                dailyDeduction = payload.dailyDeduction,
                customRules = payload.customRules
            )
        }
        _filter.value = FilterState()
        viewModelScope.launch(Dispatchers.IO) {
            db.withTransaction {
                dao.deleteAll()
                if (payload.expenses.isNotEmpty()) {
                    dao.insertAllReplace(payload.expenses.map { it.toEntity() })
                }
            }
            saveMeta(updated)
        }
    }

    fun resetAll() {
        val updated = _meta.updateAndGet {
            it.copy(totalBalance = 0.0, dailyDeduction = 0.0, customRules = emptyMap())
        }
        _filter.value = FilterState()
        itemTitle = ""
        itemAmount = ""
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteAll()
            prefs.edit().remove(KEY_LAST_DEDUCT_DAY).remove(KEY_CUSTOM_RULES_JSON).apply()
            saveMeta(updated)
        }
    }

    private fun saveMeta(meta: MetaState) {
        val rulesObj = JSONObject()
        meta.customRules.forEach { (k, v) -> rulesObj.put(k, v) }
        prefs.edit()
            .putLong(KEY_BALANCE, meta.totalBalance.toBits())
            .putLong(KEY_DAILY_DEDUCTION, meta.dailyDeduction.toBits())
            .putBoolean(KEY_DARK_MODE, meta.isDarkMode)
            .putString(KEY_CUSTOM_RULES_JSON, rulesObj.toString())
            .apply()
    }
}
