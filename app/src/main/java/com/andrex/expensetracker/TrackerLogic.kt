package com.andrex.expensetracker

import android.content.SharedPreferences
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private val DATE_KEY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
private val MONTH_DISPLAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
private val MONTH_SHORT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
private val DATE_DISPLAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.getDefault())
private val LOG_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM dd, hh:mm a", Locale.getDefault())

private val KEYWORD_PATTERNS: List<Pair<String, List<Regex>>> = listOf(
    "Bills" to listOf(
        "water bill", "bill", "electric", "electricity", "kuryente", "cotelco",
        "internet", "wifi", "pldt", "globe", "converge", "rent", "boarding", "tuition"
    ),
    "Food" to listOf(
        "food", "lunch", "dinner", "breakfast", "snack", "coffee", "kape", "milk tea",
        "milktea", "rice", "ulam", "bread", "jollibee", "mcdo", "chowking",
        "mang inasal", "water", "tubig", "burger", "pizza", "merienda"
    ),
    "Fare" to listOf(
        "fare", "pamasahe", "jeep", "jeepney", "tricycle", "trike", "bus", "van",
        "grab", "angkas", "maxim", "gas", "gasoline", "fuel", "motor", "parking", "toll"
    ),
    "Shopping" to listOf(
        "shop", "shopee", "lazada", "tiktok", "clothes", "shirt", "shoes",
        "grocery", "soap", "shampoo", "mall", "gaisano", "kcc", "sm"
    ),
    "Load" to listOf(
        "load", "promo", "data", "gcash", "maya", "smart", "tnt", "tm",
        "dito", "topup", "top up", "diamond", "dias"
    )
).map { (cat, words) ->
    cat to words.map { kw -> Regex("\\b${Regex.escape(kw)}\\b") }
}

private val idSequence = AtomicLong(0L)

internal fun nextPositiveId(): Long = idSequence.updateAndGet { prev ->
    val candidate = (System.currentTimeMillis().coerceAtLeast(1L) * 1_000L) and Long.MAX_VALUE
    val next = if (candidate > prev) candidate else prev + 1L
    next.coerceAtLeast(1L)
}

internal fun detectCategory(title: String, customRules: Map<String, String>): String? {
    val clean = title.trim().lowercase(Locale.US)
    customRules[clean]?.let { saved ->
        if (saved in CATEGORIES) return saved
    }
    for ((category, patterns) in KEYWORD_PATTERNS) {
        if (patterns.any { it.containsMatchIn(clean) }) return category
    }
    return null
}

internal fun sanitizeCategory(raw: String): String =
    CATEGORIES.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } ?: "Others"

internal fun isNewerVersion(latest: String, current: String): Boolean {
    val latestParts = latest.removePrefix("v").trim().substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
    val currentParts = current.removePrefix("v").trim().substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(latestParts.size, currentParts.size)) {
        val l = latestParts.getOrElse(i) { 0 }
        val c = currentParts.getOrElse(i) { 0 }
        if (l != c) return l > c
    }
    return false
}

internal fun defaultWhatsNewNotes(): String = """
    • Room-Synced Balance & Undo: Transactional balance updates, Undo on delete, and auto-snapshots.
    • Per-Category Budgets & Recurring Bills: Set category limits and daily/weekly/monthly bills.
    • Home Widget & Shortcuts: Check balance on your home screen and jump straight to Add Expense/Cash.
    • CSV Import & Month Trends: Import CSV logs and view Month-over-Month spending trends.
""".trimIndent()

internal fun readSafeDouble(prefs: SharedPreferences, key: String, fallback: Double): Double = try {
    val parsed = Double.fromBits(prefs.getLong(key, fallback.toBits()))
    if (parsed.isFinite()) parsed else fallback
} catch (_: ClassCastException) {
    fallback
}

internal fun advanceDueEpochDay(currentEpochDay: Long, frequency: RecurringFrequency): Long {
    val d = LocalDate.ofEpochDay(currentEpochDay)
    return when (frequency) {
        RecurringFrequency.DAILY -> d.plusDays(1)
        RecurringFrequency.WEEKLY -> d.plusWeeks(1)
        RecurringFrequency.MONTHLY -> d.plusMonths(1)
    }.toEpochDay()
}

internal fun buildMissedDailyDeductions(
    lastDayStr: String?,
    dailyDeduction: Double
): Pair<Double, List<ExpenseLog>> {
    if (dailyDeduction <= 0.0 || !dailyDeduction.isFinite()) return 0.0 to emptyList()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val lastDate = lastDayStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return 0.0 to emptyList()
    val daysElapsed = ChronoUnit.DAYS.between(lastDate, today).coerceIn(0L, 365L)
    if (daysElapsed <= 0L) return 0.0 to emptyList()

    val nowMillis = System.currentTimeMillis()
    val missedEntries = (daysElapsed downTo 1L).map { offset ->
        val entryDate = lastDate.plusDays(offset)
        val ts = if (offset == daysElapsed) nowMillis else entryDate.atStartOfDay(zone).toInstant().toEpochMilli()
        ExpenseLog(nextPositiveId(), "Daily Auto-Deduction", dailyDeduction, "Bills", ts, isIncome = false)
    }
    return (dailyDeduction * daysElapsed) to missedEntries
}

internal fun buildTrackerUiState(
    list: List<ExpenseLog>,
    isDarkMode: Boolean,
    totalBalance: Double,
    dailyDeduction: Double,
    monthlyBudget: Double,
    catBudgets: Map<String, Double>,
    bills: List<RecurringBill>,
    rules: Map<String, String>,
    filter: FilterState
): TrackerUiState {
    val q = filter.searchQuery.trim().lowercase(Locale.US)
    val filtered = list.filter { entry ->
        val matchesDate = filter.selectedDateKey == null || toDateKey(entry.timestamp) == filter.selectedDateKey
        val matchesMonth = filter.selectedMonthKey == null || toMonthKey(entry.timestamp) == filter.selectedMonthKey
        val matchesCat = when (filter.selectedFilter) {
            "All" -> true
            "Cash In" -> entry.isIncome
            else -> !entry.isIncome && entry.category == filter.selectedFilter
        }
        val matchesSearch = q.isEmpty() ||
            entry.title.lowercase(Locale.US).contains(q) ||
            entry.category.lowercase(Locale.US).contains(q)
        matchesDate && matchesMonth && matchesCat && matchesSearch
    }
    val hasActiveFilter = filter.selectedDateKey != null || filter.selectedMonthKey != null ||
        filter.selectedFilter != "All" || q.isNotEmpty()
    val banner = if (hasActiveFilter) {
        val parts = buildList {
            filter.selectedDateKey?.let { add(formatDisplayDateKey(it)) }
            filter.selectedMonthKey?.let { add(formatDisplayMonthKey(it)) }
            if (filter.selectedFilter != "All") add(filter.selectedFilter)
            if (q.isNotEmpty()) add("\"${filter.searchQuery.trim()}\"")
        }
        val spentSum = filtered.filter { !it.isIncome }.sumOf { it.amount }
        val addedSum = filtered.filter { it.isIncome }.sumOf { it.amount }
        "Filter: ${parts.joinToString(" • ")}" to (spentSum to addedSum)
    } else null
    val emptyMsg = when {
        filter.searchQuery.isNotBlank() -> "No logs matching \"${filter.searchQuery.trim()}\"."
        filter.selectedDateKey != null -> "No logs recorded on ${formatDisplayDateKey(filter.selectedDateKey)}."
        filter.selectedMonthKey != null -> "No logs recorded in ${formatDisplayMonthKey(filter.selectedMonthKey)}."
        filter.selectedFilter == "Cash In" -> "No Cash In entries found."
        filter.selectedFilter != "All" -> "No ${filter.selectedFilter} expenses found."
        else -> "No logs yet. Add your first expense above."
    }
    return TrackerUiState(
        isDarkMode = isDarkMode,
        totalBalance = totalBalance,
        dailyDeduction = dailyDeduction,
        monthlyBudget = monthlyBudget,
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
}

internal fun computePeriodTotals(expenses: List<ExpenseLog>): Triple<Double, Double, Double> {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfDay = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val weekStartDate = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val startOfWeek = weekStartDate.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfWeek = weekStartDate.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val monthStartDate = today.withDayOfMonth(1)
    val startOfMonth = monthStartDate.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfMonth = monthStartDate.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()

    var todayNet = 0.0
    var weekNet = 0.0
    var monthNet = 0.0
    for (item in expenses) {
        val signed = if (item.isIncome) item.amount else -item.amount
        if (item.timestamp >= startOfMonth && item.timestamp < endOfMonth) monthNet += signed
        if (item.timestamp >= startOfWeek && item.timestamp < endOfWeek) weekNet += signed
        if (item.timestamp >= startOfDay && item.timestamp < endOfDay) todayNet += signed
    }
    return Triple(todayNet, weekNet, monthNet)
}

internal fun computeMonthSpent(expenses: List<ExpenseLog>): Double {
    val zone = ZoneId.systemDefault()
    val monthStart = LocalDate.now(zone).withDayOfMonth(1)
    val startOfMonth = monthStart.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfMonth = monthStart.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return expenses.sumOf {
        if (!it.isIncome && it.timestamp >= startOfMonth && it.timestamp < endOfMonth) it.amount else 0.0
    }
}

internal fun computeCategorySpentThisMonth(expenses: List<ExpenseLog>): Map<String, Double> {
    val zone = ZoneId.systemDefault()
    val monthStart = LocalDate.now(zone).withDayOfMonth(1)
    val startOfMonth = monthStart.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfMonth = monthStart.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val map = LinkedHashMap<String, Double>()
    for (entry in expenses) {
        if (!entry.isIncome && entry.timestamp >= startOfMonth && entry.timestamp < endOfMonth && entry.amount > 0.0) {
            val cat = sanitizeCategory(entry.category)
            map[cat] = (map[cat] ?: 0.0) + entry.amount
        }
    }
    return map
}

internal fun computeCategoryTotals(expenses: List<ExpenseLog>): List<Pair<String, Double>> {
    val sums = LinkedHashMap<String, Double>()
    expenses.forEach { entry ->
        if (!entry.isIncome && entry.amount > 0.0) {
            val cat = sanitizeCategory(entry.category)
            sums[cat] = (sums[cat] ?: 0.0) + entry.amount
        }
    }
    return sums.entries.map { it.key to it.value }.sortedByDescending { it.second }
}

internal fun computeMonthlyTrends(expenses: List<ExpenseLog>, monthsBack: Int = 6): List<MonthTrendPoint> {
    val currentYm = YearMonth.now()
    val grouped = HashMap<String, Pair<Double, Double>>()
    for (e in expenses) {
        val key = toMonthKey(e.timestamp)
        val cur = grouped[key] ?: (0.0 to 0.0)
        grouped[key] = if (e.isIncome) (cur.first to cur.second + e.amount) else (cur.first + e.amount to cur.second)
    }
    return ((monthsBack - 1) downTo 0).map { offset ->
        val ym = currentYm.minusMonths(offset.toLong())
        val key = ym.toString()
        val totals = grouped[key] ?: (0.0 to 0.0)
        MonthTrendPoint(key, ym.format(MONTH_SHORT_FMT), totals.first, totals.second)
    }
}

internal fun toDateKey(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE_KEY_FMT)

internal fun toMonthKey(millis: Long): String =
    YearMonth.from(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()).toString()

internal fun availableMonthKeys(expenses: List<ExpenseLog>): List<String> =
    expenses.map { toMonthKey(it.timestamp) }.distinct().sortedDescending()

internal fun formatDisplayMonthKey(monthKey: String): String = try {
    YearMonth.parse(monthKey).format(MONTH_DISPLAY_FMT)
} catch (_: Exception) {
    monthKey
}

internal fun formatDisplayDateKey(dateKey: String): String = try {
    LocalDate.parse(dateKey, DATE_KEY_FMT).format(DATE_DISPLAY_FMT)
} catch (_: Exception) {
    dateKey
}

internal fun formatEpochDay(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(DATE_DISPLAY_FMT)

internal fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime().format(LOG_DATE_FMT)
