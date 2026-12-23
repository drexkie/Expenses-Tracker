package com.andrex.expensetracker

import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

internal object LedgerMaintenance {
    val ledgerMutex = Mutex()

    suspend fun ensureSeededMetaLocked(
        prefs: SharedPreferences,
        db: ExpenseDatabase
    ): LedgerMetaEntity {
        val expenseDao = db.expenseDao()
        val metaDao = db.ledgerMetaDao()
        if (!prefs.getBoolean(KEY_MIGRATED_ROOM, false)) {
            val legacy = loadExpenses(prefs)
            if (legacy.isNotEmpty()) expenseDao.insertAllIgnore(legacy.map { it.toEntity() })
            prefs.edit().putBoolean(KEY_MIGRATED_ROOM, true).commit()
        }
        val existing = metaDao.getMetaBlocking()
        if (existing != null && existing.seededFromPrefs) return existing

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
        return seeded
    }

    suspend fun initializeAndProcessDue(
        context: Context,
        prefs: SharedPreferences,
        db: ExpenseDatabase
    ): LedgerMetaEntity = ledgerMutex.withLock {
        initializeAndProcessDueLocked(context, prefs, db)
    }

    suspend fun initializeAndProcessDueLocked(
        context: Context,
        prefs: SharedPreferences,
        db: ExpenseDatabase
    ): LedgerMetaEntity {
        val expenseDao = db.expenseDao()
        val metaDao = db.ledgerMetaDao()
        val billDao = db.recurringBillDao()
        val today = LocalDate.now()
        val todayEpoch = today.toEpochDay()
        val zone = ZoneId.systemDefault()
        val nowMillis = System.currentTimeMillis()
        var changedEntries = false
        lateinit var finalMeta: LedgerMetaEntity

        db.withTransaction {
            val meta = ensureSeededMetaLocked(prefs, db)
            val (dailyTotal, dailyEntries) = buildMissedDailyDeductions(meta.lastDeductDay, meta.dailyDeduction)

            val dueBills = billDao.getEnabled()
            val billEntries = mutableListOf<ExpenseLog>()
            val updatedBills = mutableListOf<RecurringBillEntity>()
            var billTotal = 0.0
            for (bill in dueBills) {
                val model = bill.toModel()
                if (!model.amount.isFinite() || model.amount <= 0.0) continue
                val anchorDay = resolvedAnchorDay(model.anchorEpochDay, model.nextDueEpochDay)
                var nextDay = model.nextDueEpochDay
                var paid = model.paidCount
                var count = 0
                while (
                    nextDay <= todayEpoch &&
                    count < 365 &&
                    !isBillCompleted(model.frequency, anchorDay, nextDay, model.durationMonths, paid)
                ) {
                    val ts = if (nextDay == todayEpoch) nowMillis
                    else LocalDate.ofEpochDay(nextDay).atStartOfDay(zone).toInstant().toEpochMilli()
                    billEntries.add(ExpenseLog(nextPositiveId(), model.title, model.amount, model.category, ts, isIncome = false))
                    billTotal += model.amount
                    paid++
                    nextDay = nextDueEpochDay(anchorDay, nextDay, model.frequency)
                    count++
                }
                val finished = isBillCompleted(model.frequency, anchorDay, nextDay, model.durationMonths, paid)
                if (count > 0 || finished) {
                    updatedBills.add(
                        bill.copy(
                            nextDueEpochDay = nextDay,
                            paidCount = paid,
                            enabled = if (finished) false else bill.enabled,
                            anchorEpochDay = anchorDay
                        )
                    )
                }
            }

            val allNewEntries = dailyEntries + billEntries
            changedEntries = allNewEntries.isNotEmpty()
            finalMeta = meta.copy(
                totalBalance = meta.totalBalance - dailyTotal - billTotal,
                lastDeductDay = today.toString()
            )
            if (changedEntries) expenseDao.insertAllIgnore(allNewEntries.map { it.toEntity() })
            if (updatedBills.isNotEmpty()) billDao.insertAll(updatedBills)
            metaDao.upsert(finalMeta)
        }
        if (changedEntries) MoxieWidgetProvider.refreshAll(context)
        return finalMeta
    }

    suspend fun importCsvDeduped(
        context: Context,
        prefs: SharedPreferences,
        db: ExpenseDatabase,
        payload: CsvImportPayload
    ): Pair<Int, Int> {
        var addedCount = 0
        db.withTransaction {
            val cur = ensureSeededMetaLocked(prefs, db)
            val insertedIds = db.expenseDao().insertAllIgnore(payload.entries.map { it.toEntity() })
            var actualDelta = 0.0
            payload.entries.forEachIndexed { idx, entry ->
                if (insertedIds.getOrElse(idx) { -1L } != -1L) {
                    addedCount++
                    actualDelta += if (entry.isIncome) abs(entry.amount) else -abs(entry.amount)
                }
            }
            if (addedCount > 0) {
                db.ledgerMetaDao().upsert(cur.copy(totalBalance = cur.totalBalance + actualDelta))
            }
        }
        if (addedCount > 0) MoxieWidgetProvider.refreshAll(context)
        return addedCount to (payload.entries.size - addedCount)
    }

    suspend fun restoreFromPayload(
        context: Context,
        db: ExpenseDatabase,
        currentMeta: LedgerMetaEntity,
        currentRules: Map<String, String>,
        payload: BackupPayload
    ) {
        saveSnapshotBeforeOverwrite(context, "pre-restore", db, currentMeta, currentRules)
        db.withTransaction {
            db.expenseDao().deleteAll()
            if (payload.expenses.isNotEmpty()) db.expenseDao().insertAllReplace(payload.expenses.map { it.toEntity() })
            db.categoryBudgetDao().deleteAll()
            if (payload.categoryBudgets.isNotEmpty()) {
                db.categoryBudgetDao().insertAll(payload.categoryBudgets.map { CategoryBudgetEntity(it.key, it.value) })
            }
            db.recurringBillDao().deleteAll()
            if (payload.recurringBills.isNotEmpty()) db.recurringBillDao().insertAll(payload.recurringBills.map { it.toEntity() })
            db.ledgerMetaDao().upsert(
                currentMeta.copy(
                    totalBalance = payload.balance,
                    dailyDeduction = payload.dailyDeduction,
                    monthlyBudget = payload.monthlyBudget,
                    lastDeductDay = LocalDate.now().toString(),
                    seededFromPrefs = true
                )
            )
        }
        MoxieWidgetProvider.refreshAll(context)
    }

    suspend fun resetLedger(
        context: Context,
        db: ExpenseDatabase,
        currentMeta: LedgerMetaEntity,
        currentRules: Map<String, String>
    ) {
        saveSnapshotBeforeOverwrite(context, "pre-reset", db, currentMeta, currentRules)
        db.withTransaction {
            db.expenseDao().deleteAll()
            db.categoryBudgetDao().deleteAll()
            db.recurringBillDao().deleteAll()
            db.ledgerMetaDao().upsert(
                currentMeta.copy(
                    totalBalance = 0.0,
                    dailyDeduction = 0.0,
                    monthlyBudget = 0.0,
                    lastDeductDay = LocalDate.now().toString(),
                    seededFromPrefs = true
                )
            )
        }
        MoxieWidgetProvider.refreshAll(context)
    }

    private suspend fun saveSnapshotBeforeOverwrite(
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
