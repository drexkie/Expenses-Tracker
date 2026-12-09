package com.andrex.expensetracker

import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import java.time.LocalDate
import java.time.ZoneId

internal object LedgerMaintenance {

    suspend fun initializeAndProcessDue(
        context: Context,
        prefs: SharedPreferences,
        db: ExpenseDatabase
    ): LedgerMetaEntity {
        val expenseDao = db.expenseDao()
        val metaDao = db.ledgerMetaDao()
        val billDao = db.recurringBillDao()

        if (!prefs.getBoolean(KEY_MIGRATED_ROOM, false)) {
            val legacy = loadExpenses(prefs)
            if (legacy.isNotEmpty()) expenseDao.insertAllIgnore(legacy.map { it.toEntity() })
            prefs.edit().putBoolean(KEY_MIGRATED_ROOM, true).commit()
        }

        var meta = metaDao.getMetaBlocking()
        if (meta == null || !meta.seededFromPrefs) {
            val seeded = LedgerMetaEntity(
                id = 1,
                totalBalance = readSafeDouble(prefs, KEY_BALANCE, 0.0),
                dailyDeduction = readSafeDouble(prefs, KEY_DAILY_DEDUCTION, 0.0).coerceAtLeast(0.0),
                monthlyBudget = readSafeDouble(prefs, KEY_MONTHLY_BUDGET, 0.0).coerceAtLeast(0.0),
                isDarkMode = prefs.getBoolean(KEY_DARK_MODE, true),
                lastDeductDay = prefs.getString(KEY_LAST_DEDUCT_DAY, null),
                seededFromPrefs = true
            )
            metaDao.upsert(seeded)
            meta = seeded
        }

        val today = LocalDate.now()
        val todayEpoch = today.toEpochDay()
        val zone = ZoneId.systemDefault()
        val nowMillis = System.currentTimeMillis()

        val (dailyTotal, dailyEntries) = buildMissedDailyDeductions(meta.lastDeductDay, meta.dailyDeduction)

        val dueBills = billDao.getEnabled()
        val billEntries = mutableListOf<ExpenseLog>()
        val updatedBills = mutableListOf<RecurringBillEntity>()
        var billTotal = 0.0
        var baseId = System.nanoTime() + 1000L

        for (bill in dueBills) {
            val model = bill.toModel()
            var nextDay = model.nextDueEpochDay
            var count = 0
            while (nextDay <= todayEpoch && count < 365) {
                val ts = if (nextDay == todayEpoch) nowMillis
                else LocalDate.ofEpochDay(nextDay).atStartOfDay(zone).toInstant().toEpochMilli()
                billEntries.add(ExpenseLog(baseId++, model.title, model.amount, model.category, ts, isIncome = false))
                billTotal += model.amount
                nextDay = advanceDueEpochDay(nextDay, model.frequency)
                count++
            }
            if (count > 0) updatedBills.add(bill.copy(nextDueEpochDay = nextDay))
        }

        val allNewEntries = dailyEntries + billEntries
        val finalMeta = meta.copy(
            totalBalance = meta.totalBalance - dailyTotal - billTotal,
            lastDeductDay = today.toString()
        )

        db.withTransaction {
            if (allNewEntries.isNotEmpty()) expenseDao.insertAllIgnore(allNewEntries.map { it.toEntity() })
            if (updatedBills.isNotEmpty()) billDao.insertAll(updatedBills)
            metaDao.upsert(finalMeta)
        }

        if (allNewEntries.isNotEmpty()) MoxieWidgetProvider.refreshAll(context)
        return finalMeta
    }

    suspend fun saveSnapshotBeforeOverwrite(
        context: Context,
        reason: String,
        db: ExpenseDatabase,
        meta: LedgerMetaEntity,
        customRules: Map<String, String>
    ) {
        val expenses = db.expenseDao().getAllBlocking().map { it.toExpenseLog() }
        val categoryBudgets = db.categoryBudgetDao().getAllBlocking().associate { it.category to it.limitAmount }
        val recurringBills = db.recurringBillDao().getAllBlocking().map { it.toModel() }
        val json = exportBackupJson(
            balance = meta.totalBalance,
            dailyDeduction = meta.dailyDeduction,
            monthlyBudget = meta.monthlyBudget,
            expenses = expenses,
            customRules = customRules,
            categoryBudgets = categoryBudgets,
            recurringBills = recurringBills
        )
        BackupRepository.saveAutoSnapshot(context, reason, json)
    }
}
