package com.andrex.expensetracker

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val CSV_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

private val CSV_DATETIME_PARSERS = listOf(
    CSV_DATE_FMT,
    DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US),
    DateTimeFormatter.ofPattern("yyyy/M/d HH:mm", Locale.US),
    DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm", Locale.US),
    DateTimeFormatter.ofPattern("M/d/yyyy HH:mm", Locale.US),
    DateTimeFormatter.ofPattern("yyyy-MM-dd h:mm a", Locale.US),
    DateTimeFormatter.ofPattern("MMM dd, yyyy h:mm a", Locale.US),
    DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.US)
)

private val CSV_DATE_ONLY_PARSERS = listOf(
    DateTimeFormatter.ISO_LOCAL_DATE,
    DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US),
    DateTimeFormatter.ofPattern("yyyy/M/d", Locale.US),
    DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US),
    DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US),
    DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US),
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
)

internal fun loadExpenses(prefs: SharedPreferences): List<ExpenseLog> {
    val raw = try { prefs.getString(KEY_EXPENSES_JSON, "[]") ?: "[]" } catch (_: ClassCastException) { "[]" }
    return try { parseExpenseArray(JSONArray(raw)) } catch (_: Exception) { emptyList() }
}

private fun parseExpenseArray(arr: JSONArray): List<ExpenseLog> {
    val usedIds = HashSet<Long>(arr.length())
    val fallbackBase = nextPositiveId()
    return buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            var id = obj.optLong("id", fallbackBase + i)
            if (id <= 0L) id = fallbackBase + i
            while (!usedIds.add(id)) id += 1L

            val isIncome = obj.optBoolean("isIncome", false)
            val title = obj.optString("title", "").trim().take(MAX_TITLE_LENGTH)
                .ifEmpty { if (isIncome) "Cash Added" else "Expense" }
            val amount = obj.optDouble("amount", 0.0)
                .takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
            val category = if (isIncome) "Cash In" else sanitizeCategory(obj.optString("category", "Others"))
            val ts = obj.optLong("timestamp", System.currentTimeMillis()).takeIf { it > 0L } ?: System.currentTimeMillis()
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
                val rawKey = keys.next()
                val k = rawKey.trim().lowercase(Locale.US)
                if (k.isNotEmpty()) put(k, sanitizeCategory(obj.optString(rawKey, "Others")))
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
    customRules: Map<String, String>,
    categoryBudgets: Map<String, Double> = emptyMap(),
    recurringBills: List<RecurringBill> = emptyList()
): String {
    val rulesObj = JSONObject().apply { customRules.forEach { (k, v) -> put(k, v) } }
    val catBudgetsObj = JSONObject().apply { categoryBudgets.forEach { (k, v) -> put(k, v) } }
    val billsArr = JSONArray().apply {
        recurringBills.forEach { b ->
            put(JSONObject().apply {
                put("id", b.id)
                put("title", b.title)
                put("amount", b.amount)
                put("category", b.category)
                put("frequency", b.frequency.name)
                put("nextDueEpochDay", b.nextDueEpochDay)
                put("enabled", b.enabled)
                put("durationMonths", b.durationMonths)
                put("paidCount", b.paidCount)
                put("autoListMonthly", b.autoListMonthly)
                put("anchorEpochDay", resolvedAnchorDay(b.anchorEpochDay, b.nextDueEpochDay))
            })
        }
    }
    return JSONObject().apply {
        put("formatVersion", 4)
        put("appVersion", VERSION_TAG)
        put("exportedAt", System.currentTimeMillis())
        put("balance", balance)
        put("dailyDeduction", dailyDeduction)
        put("monthlyBudget", monthlyBudget)
        put("expenses", encodeExpenseArray(expenses))
        put("customRules", rulesObj)
        put("categoryBudgets", catBudgetsObj)
        put("recurringBills", billsArr)
    }.toString(2)
}

internal fun parseBackupJson(raw: String): Result<BackupPayload> = try {
    if (raw.length > MAX_BACKUP_BYTES) {
        Result.failure(IllegalArgumentException("Backup file is too large."))
    } else {
        val root = JSONObject(raw.removePrefix("\uFEFF").trim())
        val arr = root.optJSONArray("expenses")
        if (arr == null) {
            Result.failure(IllegalArgumentException("Invalid backup file: missing 'expenses' list."))
        } else {
            val expenses = parseExpenseArray(arr).sortedByDescending { it.timestamp }
            val balance = root.optDouble("balance", 0.0).takeIf { it.isFinite() && abs(it) <= MAX_AMOUNT_VALUE } ?: 0.0
            val daily = root.optDouble("dailyDeduction", 0.0).takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
            val budget = root.optDouble("monthlyBudget", 0.0).takeIf { it.isFinite() && it >= 0.0 && it <= MAX_AMOUNT_VALUE } ?: 0.0
            val rulesObj = root.optJSONObject("customRules")
            val rules = buildMap {
                if (rulesObj != null) {
                    val keys = rulesObj.keys()
                    while (keys.hasNext()) {
                        val rawKey = keys.next()
                        val k = rawKey.trim().lowercase(Locale.US).take(MAX_TITLE_LENGTH)
                        if (k.isNotEmpty()) put(k, sanitizeCategory(rulesObj.optString(rawKey, "Others")))
                    }
                }
            }
            val catObj = root.optJSONObject("categoryBudgets")
            val catBudgets = buildMap {
                if (catObj != null) {
                    val keys = catObj.keys()
                    while (keys.hasNext()) {
                        val rawKey = keys.next()
                        val cat = sanitizeCategory(rawKey)
                        val lim = catObj.optDouble(rawKey, 0.0)
                        if (lim.isFinite() && lim > 0.0 && lim <= MAX_AMOUNT_VALUE) put(cat, lim)
                    }
                }
            }
            val billsArr = root.optJSONArray("recurringBills")
            val bills = buildList {
                if (billsArr != null) {
                    for (i in 0 until billsArr.length()) {
                        val b = billsArr.optJSONObject(i) ?: continue
                        val t = b.optString("title", "").trim().take(MAX_TITLE_LENGTH)
                        val amt = b.optDouble("amount", 0.0)
                        if (t.isEmpty() || !amt.isFinite() || amt <= 0.0 || amt > MAX_AMOUNT_VALUE) continue
                        val freq = runCatching { RecurringFrequency.valueOf(b.optString("frequency", "MONTHLY")) }
                            .getOrDefault(RecurringFrequency.MONTHLY)
                        val due = b.optLong("nextDueEpochDay", LocalDate.now().toEpochDay())
                        val dur = b.optInt("durationMonths", 0).coerceIn(0, MAX_BILL_DURATION_MONTHS)
                        val paid = b.optInt("paidCount", 0).coerceAtLeast(0)
                        val autoList = b.optBoolean("autoListMonthly", true)
                        val anchor = resolvedAnchorDay(b.optLong("anchorEpochDay", due), due)
                        val completed = isBillCompleted(freq, anchor, due, dur, paid)
                        add(RecurringBill(0L, t, amt, sanitizeCategory(b.optString("category", "Bills")), freq, due, b.optBoolean("enabled", true) && !completed, dur, paid, autoList, anchor))
                    }
                }
            }
            Result.success(BackupPayload(balance, daily, budget, expenses, rules, catBudgets, bills))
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

internal fun parseExpensesCsv(fileName: String, raw: String): Result<CsvImportPayload> = runCatching {
    if (raw.length > MAX_BACKUP_BYTES) error("CSV file is too large.")
    val lines = raw.removePrefix("\uFEFF").lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.toList()
    if (lines.isEmpty()) error("CSV file is empty.")
    val firstCols = parseCsvRow(lines.first())
    val startIdx = if (firstCols.firstOrNull()?.trim()?.equals("date", ignoreCase = true) == true) 1 else 0
    val zone = ZoneId.systemDefault()
    val seenCounts = HashMap<String, Int>()
    var netDelta = 0.0
    val entries = buildList {
        for (i in startIdx until lines.size) {
            val cols = parseCsvRow(lines[i])
            if (cols.size < 5) continue
            val ts = parseCsvDate(stripFormulaPrefix(cols[0]), zone) ?: continue
            val typeRaw = stripFormulaPrefix(cols[1]).trim().lowercase(Locale.US)
            val rawAmt = parseCsvAmount(stripFormulaPrefix(cols[4])) ?: continue
            if (!rawAmt.isFinite() || rawAmt == 0.0 || abs(rawAmt) > MAX_AMOUNT_VALUE) continue
            val explicitExpense = typeRaw.contains("expense") || typeRaw.contains("cash out") ||
                typeRaw.contains("debit") || typeRaw.contains("withdraw") ||
                typeRaw.contains("payment") || typeRaw.contains("sent")
            val isIncome = !explicitExpense && (
                typeRaw.contains("income") || typeRaw.contains("cash in") ||
                    typeRaw == "cash" || typeRaw.contains("deposit") ||
                    typeRaw.contains("credit") || typeRaw.contains("salary") ||
                    (typeRaw.isEmpty() && rawAmt > 0.0)
                )
            val absAmt = abs(rawAmt)
            val title = stripFormulaPrefix(cols[3]).trim().take(MAX_TITLE_LENGTH)
                .ifEmpty { if (isIncome) "Cash Added" else "Imported Expense" }
            val cat = if (isIncome) "Cash In" else sanitizeCategory(stripFormulaPrefix(cols[2]))
            val key = "$ts|$isIncome|$cat|$title|${String.format(Locale.US, "%.2f", absAmt)}"
            val occ = (seenCounts[key] ?: 0) + 1
            seenCounts[key] = occ
            add(ExpenseLog(deterministicCsvId("$key|$occ"), title, absAmt, cat, ts, isIncome))
            netDelta += if (isIncome) absAmt else -absAmt
        }
    }
    if (entries.isEmpty()) error("No valid expense rows found in CSV (expected Date,Type,Category,Title,Amount).")
    CsvImportPayload(fileName, entries, netDelta)
}

internal fun parseCsvAmount(raw: String): Double? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val isParenNegative = trimmed.startsWith("(") && trimmed.endsWith(")")
    var normalized = trimmed.removePrefix("(").removeSuffix(")")
        .replace("PHP", "", ignoreCase = true)
        .replace("₱", "")
        .replace("$", "")
        .replace(",", "")
        .replace(" ", "")
        .trim()
    if (isParenNegative && !normalized.startsWith("-")) normalized = "-$normalized"
    return normalized.toDoubleOrNull()
}

private fun deterministicCsvId(seed: String): Long {
    val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
    val raw = ByteBuffer.wrap(digest, 0, 8).getLong() and Long.MAX_VALUE
    return if (raw == 0L) 1L else raw
}

private fun parseCsvDate(raw: String, zone: ZoneId): Long? {
    val clean = raw.trim()
    runCatching { return Instant.parse(clean).toEpochMilli() }
    for (fmt in CSV_DATETIME_PARSERS) {
        runCatching { return LocalDateTime.parse(clean, fmt).atZone(zone).toInstant().toEpochMilli() }
    }
    for (fmt in CSV_DATE_ONLY_PARSERS) {
        runCatching { return LocalDate.parse(clean, fmt).atStartOfDay(zone).toInstant().toEpochMilli() }
    }
    return null
}

private fun parseCsvRow(line: String): List<String> {
    val result = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        when {
            ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                cur.append('"')
                i++
            }
            ch == '"' -> inQuotes = !inQuotes
            ch == ',' && !inQuotes -> {
                result.add(cur.toString())
                cur.clear()
            }
            else -> cur.append(ch)
        }
        i++
    }
    result.add(cur.toString())
    return result
}

private fun stripFormulaPrefix(v: String): String =
    if (v.length >= 2 && v[0] == '\'' && v[1] in charArrayOf('=', '+', '-', '@', '\t', '\r')) v.substring(1) else v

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
