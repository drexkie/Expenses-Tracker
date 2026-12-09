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

private val DATE_KEY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
private val MONTH_DISPLAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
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
    • Spending Summary Charts: Donut, Pie & Bar views with Cash In preview.
    • Monthly Budget & Custom Rules: Track monthly limits and manage saved keywords.
    • Backdating & Validation: Pick any date on entries and get clear input feedback.
    • Verified Updates & Safer Exports: Signed APK checks and formula-safe CSV export.
""".trimIndent()

internal fun readSafeDouble(prefs: SharedPreferences, key: String, fallback: Double): Double = try {
    val parsed = Double.fromBits(prefs.getLong(key, fallback.toBits()))
    if (parsed.isFinite()) parsed else fallback
} catch (_: ClassCastException) {
    fallback
}

internal fun buildMissedDailyDeductions(
    prefs: SharedPreferences,
    dailyDeduction: Double
): Pair<Double, List<ExpenseLog>> {
    if (dailyDeduction <= 0.0 || !dailyDeduction.isFinite()) return 0.0 to emptyList()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val lastDayStr = try { prefs.getString(KEY_LAST_DEDUCT_DAY, null) } catch (_: ClassCastException) { null }
    val lastDate = lastDayStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return 0.0 to emptyList()
    val daysElapsed = ChronoUnit.DAYS.between(lastDate, today).coerceIn(0L, 365L)
    if (daysElapsed <= 0L) return 0.0 to emptyList()

    val baseId = System.nanoTime()
    val nowMillis = System.currentTimeMillis()
    val missedEntries = (daysElapsed downTo 1L).map { offset ->
        val entryDate = lastDate.plusDays(offset)
        val ts = if (offset == daysElapsed) nowMillis else entryDate.atStartOfDay(zone).toInstant().toEpochMilli()
        ExpenseLog(baseId + offset, "Daily Auto-Deduction", dailyDeduction, "Bills", ts, isIncome = false)
    }
    return (dailyDeduction * daysElapsed) to missedEntries
}

internal fun computePeriodTotals(expenses: List<ExpenseLog>): Triple<Double, Double, Double> {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val startOfWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        .atStartOfDay(zone).toInstant().toEpochMilli()
    val startOfMonth = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    var todayNet = 0.0
    var weekNet = 0.0
    var monthNet = 0.0
    for (item in expenses) {
        val signed = if (item.isIncome) item.amount else -item.amount
        if (item.timestamp >= startOfMonth) monthNet += signed
        if (item.timestamp >= startOfWeek) weekNet += signed
        if (item.timestamp >= startOfDay) todayNet += signed
    }
    return Triple(todayNet, weekNet, monthNet)
}

internal fun computeMonthSpent(expenses: List<ExpenseLog>): Double {
    val zone = ZoneId.systemDefault()
    val startOfMonth = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return expenses.sumOf { if (!it.isIncome && it.timestamp >= startOfMonth) it.amount else 0.0 }
}

internal fun computeCategoryTotals(expenses: List<ExpenseLog>): List<Pair<String, Double>> {
    val sums = LinkedHashMap<String, Double>()
    expenses.forEach { entry ->
        if (!entry.isIncome && entry.amount > 0.0) {
            val cat = entry.category.ifBlank { "Others" }
            sums[cat] = (sums[cat] ?: 0.0) + entry.amount
        }
    }
    return sums.entries.map { it.key to it.value }.sortedByDescending { it.second }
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

internal fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime().format(LOG_DATE_FMT)
