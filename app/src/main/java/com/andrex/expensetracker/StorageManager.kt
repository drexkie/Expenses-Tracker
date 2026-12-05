package com.andrex.expensetracker

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

class StorageManager(context: Context) {
    private val prefs = context.getSharedPreferences("expense_tracker_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun getEntries(): List<ExpenseEntry> {
        val json = prefs.getString("entries", "[]") ?: "[]"
        val type = object : TypeToken<List<ExpenseEntry>>() {}.type
        return gson.fromJson(json, type)
    }

    fun saveEntries(entries: List<ExpenseEntry>) {
        prefs.edit().putString("entries", gson.toJson(entries)).apply()
    }

    fun addEntry(entry: ExpenseEntry) {
        val current = getEntries().toMutableList()
        current.add(0, entry)
        saveEntries(current)
    }

    fun clearAllEntries() {
        saveEntries(emptyList())
    }

    fun isDarkMode(): Boolean = prefs.getBoolean("dark_mode", true)

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean("dark_mode", enabled).apply()
    }

    fun getLastSyncTime(): String = prefs.getString("last_sync", "Never") ?: "Never"

    fun updateSyncTime(timeStr: String) {
        prefs.edit().putString("last_sync", timeStr).apply()
    }

    fun getHandMoney(entries: List<ExpenseEntry>): Double = entries.sumOf { it.amount }

    fun getTodayNet(entries: List<ExpenseEntry>): Double {
        val today = LocalDate.now()
        return entries.filter { toLocalDate(it.timestamp) == today }.sumOf { it.amount }
    }

    fun getWeekNet(entries: List<ExpenseEntry>): Double {
        val now = LocalDate.now()
        val weekFields = WeekFields.of(Locale.getDefault())
        val currentWeek = now.get(weekFields.weekOfWeekBasedYear())
        val currentYear = now.year
        return entries.filter {
            val d = toLocalDate(it.timestamp)
            d.year == currentYear && d.get(weekFields.weekOfWeekBasedYear()) == currentWeek
        }.sumOf { it.amount }
    }

    fun getMonthNet(entries: List<ExpenseEntry>): Double {
        val now = LocalDate.now()
        return entries.filter {
            val d = toLocalDate(it.timestamp)
            d.year == now.year && d.month == now.month
        }.sumOf { it.amount }
    }

    private fun toLocalDate(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
}
