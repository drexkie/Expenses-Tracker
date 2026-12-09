package com.andrex.expensetracker

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CSV_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

internal fun loadExpenses(prefs: SharedPreferences): List<ExpenseLog> {
    val raw = try { prefs.getString(KEY_EXPENSES_JSON, "[]") ?: "[]" } catch (_: ClassCastException) { "[]" }
    return try { parseExpenseArray(JSONArray(raw)) } catch (_: Exception) { emptyList() }
}

private fun parseExpenseArray(arr: JSONArray): List<ExpenseLog> {
    val usedIds = HashSet<Long>(arr.length())
    val fallbackBase = System.nanoTime()
    return buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            var id = obj.optLong("id", fallbackBase + i)
            if (id <= 0L) id = fallbackBase + i
            while (!usedIds.add(id)) id += 1L

            val isIncome = obj.optBoolean("isIncome", false)
            val rawTitle = obj.optString("title", "").trim().take(MAX_TITLE_LENGTH)
            val title = rawTitle.ifEmpty { if (isIncome) "Cash Added" else "Expense" }
            val amount = obj.optDouble("amount", 0.0)
                .takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
            val rawCat = obj.optString("category", "Others")
            val category = if (isIncome) "Cash In" else sanitizeCategory(rawCat)
            val ts = obj.optLong("timestamp", System.currentTimeMillis())
                .takeIf { it > 0L } ?: System.currentTimeMillis()

            add(ExpenseLog(id, title, amount, category, ts, isIncome))
        }
    }
}

private fun encodeExpenseArray(expenses: List<ExpenseLog>): JSONArray {
    val arr = JSONArray()
    expenses.forEach { item ->
        arr.put(JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("amount", item.amount)
            put("category", item.category)
            put("timestamp", item.timestamp)
            put("isIncome", item.isIncome)
        })
    }
    return arr
}

internal fun loadCustomRules(prefs: SharedPreferences): Map<String, String> {
    val raw = try { prefs.getString(KEY_CUSTOM_RULES_JSON, "{}") ?: "{}" } catch (_: ClassCastException) { "{}" }
    return try {
        val obj = JSONObject(raw)
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim().lowercase(Locale.US)
                if (k.isNotEmpty()) put(k, sanitizeCategory(obj.optString(k, "Others")))
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }
}

internal fun exportBackupJson(
    balance: Double,
    dailyDeduction: Double,
    monthlyBudget: Double,
    expenses: List<ExpenseLog>,
    customRules: Map<String, String>
): String {
    val rulesObj = JSONObject().apply { customRules.forEach { (k, v) -> put(k, v) } }
    return JSONObject().apply {
        put("formatVersion", 2)
        put("appVersion", VERSION_TAG)
        put("exportedAt", System.currentTimeMillis())
        put("balance", balance)
        put("dailyDeduction", dailyDeduction)
        put("monthlyBudget", monthlyBudget)
        put("expenses", encodeExpenseArray(expenses))
        put("customRules", rulesObj)
    }.toString(2)
}

internal fun parseBackupJson(raw: String): Result<BackupPayload> = try {
    if (raw.length > MAX_BACKUP_BYTES) {
        Result.failure(IllegalArgumentException("Backup file is too large."))
    } else {
        val root = JSONObject(raw.trim())
        val arr = root.optJSONArray("expenses")
        if (arr == null) {
            Result.failure(IllegalArgumentException("Invalid backup file: missing 'expenses' list."))
        } else {
            val expenses = parseExpenseArray(arr).sortedByDescending { it.timestamp }
            val balance = root.optDouble("balance", 0.0)
                .takeIf { it.isFinite() && kotlin.math.abs(it) <= MAX_AMOUNT_VALUE } ?: 0.0
            val dailyDeduction = root.optDouble("dailyDeduction", 0.0)
                .takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
            val monthlyBudget = root.optDouble("monthlyBudget", 0.0)
                .takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
            val rulesObj = root.optJSONObject("customRules")
            val rules = buildMap {
                if (rulesObj != null) {
                    val keys = rulesObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next().trim().lowercase(Locale.US).take(MAX_TITLE_LENGTH)
                        if (k.isNotEmpty()) put(k, sanitizeCategory(rulesObj.optString(k, "Others")))
                    }
                }
            }
            Result.success(BackupPayload(balance, dailyDeduction, monthlyBudget, expenses, rules))
        }
    }
} catch (e: Exception) {
    Result.failure(IllegalArgumentException("Could not read backup file: ${e.message ?: "invalid JSON"}"))
}

internal fun exportExpensesCsv(expenses: List<ExpenseLog>): String {
    val zone = ZoneId.systemDefault()
    return buildString {
        appendLine("Date,Type,Category,Title,Amount")
        expenses.forEach { item ->
            val dateStr = Instant.ofEpochMilli(item.timestamp).atZone(zone).toLocalDateTime().format(CSV_DATE_FMT)
            val typeStr = if (item.isIncome) "Income" else "Expense"
            val signedAmount = if (item.isIncome) item.amount else -item.amount
            append(csvEscape(dateStr)).append(',').append(typeStr).append(',')
            append(csvEscape(item.category)).append(',').append(csvEscape(item.title)).append(',')
            appendLine(String.format(Locale.US, "%.2f", signedAmount))
        }
    }
}

private fun csvEscape(value: String): String {
    val trimmed = value.trimStart()
    val neutralized = if (
        trimmed.startsWith("=") || trimmed.startsWith("+") ||
        trimmed.startsWith("-") || trimmed.startsWith("@") ||
        value.startsWith("\t") || value.startsWith("\r")
    ) "'$value" else value
    return if (
        neutralized.contains(',') || neutralized.contains('"') ||
        neutralized.contains('\n') || neutralized.contains('\r')
    ) "\"${neutralized.replace("\"", "\"\"")}\"" else neutralized
}
