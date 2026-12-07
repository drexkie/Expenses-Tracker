package com.andrex.expensetracker

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

internal const val PREFS_NAME = "expense_tracker_prefs"
internal const val KEY_BALANCE = "total_balance"
internal const val KEY_DAILY_DEDUCTION = "daily_deduction"
internal const val KEY_DARK_MODE = "dark_mode"
internal const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
internal const val KEY_CUSTOM_RULES_JSON = "custom_category_rules_json"
internal const val KEY_EXPENSES_JSON = "expenses_json"
internal const val KEY_LAST_SEEN_WHATS_NEW_VER = "last_seen_whats_new_ver"
internal const val KEY_LAST_SEEN_TUTORIAL_VER = "last_seen_tutorial_ver"

internal val VERSION_TAG = "v${BuildConfig.VERSION_NAME}"
internal val APP_VERSION = "$VERSION_TAG (Build ${BuildConfig.VERSION_CODE})"
internal const val REPO_RELEASES_URL = "https://github.com/drexkie/Expenses-Tracker/releases/latest"
internal const val LATEST_RELEASE_API = "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/latest"

internal val CATEGORIES = listOf("Food", "Fare", "Bills", "Shopping", "Load", "Others")

data class ExpenseLog(
    val id: Long,
    val title: String,
    val amount: Double,
    val category: String,
    val timestamp: Long,
    val isIncome: Boolean = false
)

internal sealed class UpdateResult {
    data object UpToDate : UpdateResult()
    data class Available(val tag: String, val releaseUrl: String) : UpdateResult()
    data class Error(val message: String) : UpdateResult()
}

internal fun detectCategory(title: String, customRules: Map<String, String>): String? {
    val clean = title.trim().lowercase(Locale.US)
    customRules[clean]?.let { return it }

    val keywordMap = mapOf(
        "Bills" to listOf("water bill", "bill", "electric", "electricity", "kuryente", "cotelco", "internet", "wifi", "pldt", "globe", "converge", "rent", "boarding", "tuition"),
        "Food" to listOf("food", "lunch", "dinner", "breakfast", "snack", "coffee", "kape", "milk tea", "milktea", "rice", "ulam", "bread", "jollibee", "mcdo", "chowking", "mang inasal", "water", "tubig", "burger", "pizza", "merienda"),
        "Fare" to listOf("fare", "pamasahe", "jeep", "jeepney", "tricycle", "trike", "bus", "van", "grab", "angkas", "maxim", "gas", "gasoline", "fuel", "motor", "parking", "toll"),
        "Shopping" to listOf("shop", "shopee", "lazada", "tiktok", "clothes", "shirt", "shoes", "grocery", "soap", "shampoo", "mall", "gaisano", "kcc", "sm"),
        "Load" to listOf("load", "promo", "data", "gcash", "maya", "smart", "tnt", "tm", "dito", "topup", "top up", "diamond", "dias")
    )

    for ((category, keywords) in keywordMap) {
        if (keywords.any { kw -> Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(clean) }) {
            return category
        }
    }
    return null
}

internal fun isNewerVersion(latest: String, current: String): Boolean {
    val latestParts = latest.removePrefix("v").trim().substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
    val currentParts = current.removePrefix("v").trim().substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
    val maxLen = maxOf(latestParts.size, currentParts.size)
    for (i in 0 until maxLen) {
        val l = latestParts.getOrElse(i) { 0 }
        val c = currentParts.getOrElse(i) { 0 }
        if (l != c) return l > c
    }
    return false
}

internal fun defaultWhatsNewNotes(): String = """
    • Fixed Item Deletion: Deleted items can now be re-added anytime without lockouts.
    • Accurate Period Colors: Weekly and monthly spending totals now highlight in red.
    • 10:00 PM Daily Review: Synced daily summary notifications with your live balance.
    • Filter Logs by Date: Pick any date in Settings to inspect items from that day.
""".trimIndent()

internal suspend fun fetchCurrentReleaseNotes(versionTag: String): String? = withContext(Dispatchers.IO) {
    val conn = (URL("https://api.github.com/repos/drexkie/Expenses-Tracker/releases/tags/$versionTag").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        connectTimeout = 6000
        readTimeout = 6000
    }
    try {
        if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        json.optString("body", "").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

internal suspend fun fetchLatestReleaseStatus(): UpdateResult = withContext(Dispatchers.IO) {
    val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        connectTimeout = 8000
        readTimeout = 8000
    }
    try {
        val code = conn.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            return@withContext UpdateResult.Error("Check failed: HTTP $code")
        }
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val tag = json.optString("tag_name", "")
        val htmlUrl = json.optString("html_url", REPO_RELEASES_URL)
        if (tag.isEmpty() || !isNewerVersion(tag, VERSION_TAG)) {
            UpdateResult.UpToDate
        } else {
            UpdateResult.Available(tag, htmlUrl)
        }
    } catch (e: Exception) {
        UpdateResult.Error("Check failed: ${e.message ?: "Network error"}")
    } finally {
        conn.disconnect()
    }
}

internal fun readSafeDouble(prefs: SharedPreferences, key: String, fallback: Double): Double {
    return try {
        Double.fromBits(prefs.getLong(key, fallback.toBits()))
    } catch (_: ClassCastException) {
        fallback
    }
}

internal fun applyDailyDeductionIfNeeded(
    prefs: SharedPreferences,
    currentList: List<ExpenseLog>
): Pair<Double, List<ExpenseLog>> {
    var bal = readSafeDouble(prefs, KEY_BALANCE, 0.0)
    val daily = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0)
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val lastDayStr = try {
        prefs.getString(KEY_LAST_DEDUCT_DAY, null)
    } catch (_: ClassCastException) {
        null
    }
    val lastDate = lastDayStr?.let {
        try { LocalDate.parse(it) } catch (_: Exception) { null }
    }
    val daysElapsed = if (lastDate != null) {
        ChronoUnit.DAYS.between(lastDate, today).coerceIn(0L, 365L)
    } else {
        0L
    }

    var list = currentList
    if (daily > 0.0 && lastDate != null && daysElapsed > 0L) {
        val baseId = System.nanoTime()
        val nowMillis = System.currentTimeMillis()
        val missedEntries = (daysElapsed downTo 1L).map { offset ->
            val entryDate = lastDate.plusDays(offset)
            val ts = if (offset == daysElapsed) {
                nowMillis
            } else {
                entryDate.atStartOfDay(zone).toInstant().toEpochMilli()
            }
            ExpenseLog(
                id = baseId + offset,
                title = "Daily Auto-Deduction",
                amount = daily,
                category = "Bills",
                timestamp = ts,
                isIncome = false
            )
        }
        bal -= daily * daysElapsed
        list = missedEntries + list
    }
    prefs.edit().putString(KEY_LAST_DEDUCT_DAY, today.toString()).apply()
    return bal to list
}

internal fun loadExpenses(prefs: SharedPreferences): List<ExpenseLog> {
    val raw = try {
        prefs.getString(KEY_EXPENSES_JSON, "[]") ?: "[]"
    } catch (_: ClassCastException) {
        "[]"
    }
    return try {
        val arr = JSONArray(raw)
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

internal fun loadCustomRules(prefs: SharedPreferences): Map<String, String> {
    val raw = try {
        prefs.getString(KEY_CUSTOM_RULES_JSON, "{}") ?: "{}"
    } catch (_: ClassCastException) {
        "{}"
    }
    return try {
        val obj = JSONObject(raw)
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

internal fun persistState(
    prefs: SharedPreferences,
    balance: Double,
    dailyDeduction: Double,
    darkMode: Boolean,
    expenses: List<ExpenseLog>,
    customRules: Map<String, String>
) {
    val rulesObj = JSONObject()
    customRules.forEach { (k, v) -> rulesObj.put(k, v) }

    val arr = JSONArray()
    expenses.forEach { item ->
        arr.put(
            JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("amount", item.amount)
                put("category", item.category)
                put("timestamp", item.timestamp)
                put("isIncome", item.isIncome)
            }
        )
    }

    prefs.edit()
        .putLong(KEY_BALANCE, balance.toBits())
        .putLong(KEY_DAILY_DEDUCTION, dailyDeduction.toBits())
        .putBoolean(KEY_DARK_MODE, darkMode)
        .putString(KEY_EXPENSES_JSON, arr.toString())
        .putString(KEY_CUSTOM_RULES_JSON, rulesObj.toString())
        .apply()
}

internal fun computePeriodTotals(expenses: List<ExpenseLog>): Triple<Double, Double, Double> {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val startOfWeek = today
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
    val startOfMonth = today
        .withDayOfMonth(1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()

    val todaySpent = expenses.filter { !it.isIncome && it.timestamp >= startOfDay }.sumOf { it.amount }
    val weekSpent = expenses.filter { !it.isIncome && it.timestamp >= startOfWeek }.sumOf { it.amount }
    val monthSpent = expenses.filter { !it.isIncome && it.timestamp >= startOfMonth }.sumOf { it.amount }
    return Triple(todaySpent, weekSpent, monthSpent)
}

internal fun toDateKey(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

internal fun formatDisplayDateKey(dateKey: String): String = try {
    val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)
    if (parsed != null) SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(parsed) else dateKey
} catch (_: Exception) {
    dateKey
}

internal fun formatDate(millis: Long): String =
    SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(millis))
