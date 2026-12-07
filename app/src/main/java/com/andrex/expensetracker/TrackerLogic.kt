package com.andrex.expensetracker

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal sealed class UpdateResult {
    data object UpToDate : UpdateResult()
    data class Available(val tag: String, val releasePageUrl: String) : UpdateResult()
    data class Error(val message: String) : UpdateResult()
}

internal fun defaultWhatsNewNotes(): String = """
    • Interactive Tutorial: Step-by-step walkthrough automatically appears on every new update and can be replayed anytime in Settings.
    • What's New Popup: Automatically displays release highlights before you start logging.
    • Filter Logs by Date: Pick any date in Settings to instantly view only what you bought on that day without scrolling.
    • GitHub Release Redirect: Update button now opens the new release directly in GitHub so you can download the APK reliably.
""".trimIndent()

internal suspend fun fetchCurrentReleaseNotes(currentTag: String): String? = withContext(Dispatchers.IO) {
    val specificUrl = "https://api.github.com/repos/drexkie/Expenses-Tracker/releases/tags/$currentTag"
    val conn = (URL(specificUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        connectTimeout = 6000
        readTimeout = 6000
    }
    try {
        if (conn.responseCode == HttpURLConnection.HTTP_OK) {
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val notes = JSONObject(body).optString("body", "").trim()
            if (notes.isNotEmpty()) return@withContext notes
        }
        null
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
        if (code != HttpURLConnection.HTTP_OK) return@withContext UpdateResult.Error("Check failed: HTTP $code")
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "")
        val htmlUrl = json.optString("html_url", REPO_RELEASES_URL).ifEmpty { REPO_RELEASES_URL }
        if (tag.isEmpty() || tag == VERSION_TAG) return@withContext UpdateResult.UpToDate
        UpdateResult.Available(tag = tag, releasePageUrl = htmlUrl)
    } catch (e: Exception) {
        UpdateResult.Error("Check failed: ${e.message ?: "Network error"}")
    } finally {
        conn.disconnect()
    }
}

internal fun detectCategory(title: String, customRules: Map<String, String>): String? {
    val clean = title.trim().lowercase(Locale.US)
    customRules[clean]?.let { return it }

    val keywordMap = mapOf(
        "Food" to listOf("food", "lunch", "dinner", "breakfast", "snack", "coffee", "kape", "milk tea", "milktea", "rice", "ulam", "bread", "jollibee", "mcdo", "chowking", "mang inasal", "water", "tubig", "burger", "pizza", "merienda"),
        "Fare" to listOf("fare", "pamasahe", "jeep", "jeepney", "tricycle", "trike", "bus", "van", "grab", "angkas", "maxim", "gas", "gasoline", "fuel", "motor", "parking", "toll"),
        "Bills" to listOf("bill", "electric", "electricity", "kuryente", "cotelco", "water bill", "internet", "wifi", "pldt", "globe", "converge", "rent", "boarding", "tuition"),
        "Shopping" to listOf("shop", "shopee", "lazada", "tiktok", "clothes", "shirt", "shoes", "grocery", "soap", "shampoo", "mall", "gaisano", "kcc", "sm"),
        "Load" to listOf("load", "promo", "data", "gcash", "maya", "smart", "tnt", "tm", "dito", "topup", "top up", "diamond", "dias")
    )
    for ((category, keywords) in keywordMap) {
        if (keywords.any { kw -> clean.contains(kw) }) return category
    }
    return null
}

internal fun readSafeDouble(prefs: SharedPreferences, key: String, fallback: Double): Double =
    try { Double.fromBits(prefs.getLong(key, fallback.toBits())) } catch (_: ClassCastException) { fallback }

internal fun applyDailyDeductionIfNeeded(prefs: SharedPreferences, currentList: List<ExpenseLog>): Pair<Double, List<ExpenseLog>> {
    var bal = readSafeDouble(prefs, "total_balance", 0.0)
    val daily = readSafeDouble(prefs, "daily_deduction", 0.0)
    val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val lastDay = try { prefs.getString("last_deduct_day", null) } catch (_: ClassCastException) { null }
    var list = currentList
    if (daily > 0.0 && lastDay != null && lastDay != todayKey) {
        bal -= daily
        list = listOf(
            ExpenseLog(id = System.nanoTime(), title = "Daily Auto-Deduction", amount = daily, category = "Bills", timestamp = System.currentTimeMillis(), isIncome = false)
        ) + list
    }
    prefs.edit().putString("last_deduct_day", todayKey).apply()
    return bal to list
}

internal fun loadExpenses(prefs: SharedPreferences): List<ExpenseLog> {
    val raw = try { prefs.getString("expenses_json", "[]") ?: "[]" } catch (_: ClassCastException) { "[]" }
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
    } catch (_: Exception) { emptyList() }
}

internal fun loadCustomRules(prefs: SharedPreferences): Map<String, String> {
    val raw = try { prefs.getString("custom_category_rules_json", "{}") ?: "{}" } catch (_: ClassCastException) { "{}" }
    return try {
        val obj = JSONObject(raw)
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, obj.optString(k, "Others"))
            }
        }
    } catch (_: Exception) { emptyMap() }
}

internal fun persistState(
    prefs: SharedPreferences,
    balance: Double,
    dailyDeduction: Double,
    darkMode: Boolean,
    expenses: List<ExpenseLog>,
    customRules: Map<String, String>
) {
    val arr = JSONArray()
    expenses.forEach { item ->
        arr.put(JSONObject().apply {
            put("id", item.id); put("title", item.title); put("amount", item.amount)
            put("category", item.category); put("timestamp", item.timestamp); put("isIncome", item.isIncome)
        })
    }
    val rulesObj = JSONObject().apply { customRules.forEach { (k, v) -> put(k, v) } }
    prefs.edit()
        .putLong("total_balance", balance.toBits())
        .putLong("daily_deduction", dailyDeduction.toBits())
        .putBoolean("dark_mode", darkMode)
        .putString("expenses_json", arr.toString())
        .putString("custom_category_rules_json", rulesObj.toString())
        .apply()
}

internal fun toDateKey(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

internal fun formatDisplayDateKey(dateKey: String): String =
    try {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)
        if (parsed != null) SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(parsed) else dateKey
    } catch (_: Exception) { dateKey }

internal fun formatDate(millis: Long): String =
    SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date(millis))
    
