package com.andrex.expensetracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LedgerLogicAndBackupTest {

    @Test
    fun detectCategory_prefersCustomRulesAndKeywordBoundaries() {
        val rules = mapOf("iced matcha" to "Food")
        assertEquals("Food", detectCategory("Iced Matcha", rules))
        assertEquals("Bills", detectCategory("Monthly Water Bill", emptyMap()))
        assertEquals("Food", detectCategory("Drinking Water", emptyMap()))
        assertNull(detectCategory("Custom Unmatched Item", emptyMap()))
    }

    @Test
    fun isNewerVersion_handlesMultiDigitPatchAndSuffixes() {
        assertTrue(isNewerVersion("v1.0.10", "v1.0.9"))
        assertTrue(isNewerVersion("1.1.0", "v1.0.99"))
        assertFalse(isNewerVersion("v1.0.5-rc1", "v1.0.5"))
        assertFalse(isNewerVersion("v1.0.4", "v1.0.5"))
    }

    @Test
    fun periodCalculations_excludeFutureDatedEntries() {
        val zone = ZoneId.systemDefault()
        val todayNoon = LocalDate.now(zone).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val nextMonth = LocalDate.now(zone).plusMonths(2).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val logs = listOf(
            ExpenseLog(1L, "Salary", 1000.0, "Cash In", todayNoon, isIncome = true),
            ExpenseLog(2L, "Lunch", 200.0, "Food", todayNoon, isIncome = false),
            ExpenseLog(3L, "Future Trip", 500.0, "Fare", nextMonth, isIncome = false)
        )

        val (todayNet, weekNet, monthNet) = computePeriodTotals(logs)
        assertEquals(800.0, todayNet, 0.001)
        assertEquals(800.0, weekNet, 0.001)
        assertEquals(800.0, monthNet, 0.001)
        assertEquals(200.0, computeMonthSpent(logs), 0.001)
        assertEquals(200.0, computeCategorySpentThisMonth(logs)["Food"] ?: 0.0, 0.001)
    }

    @Test
    fun buildMissedDailyDeductions_capsAt365DaysAndProducesPositiveIds() {
        val lastYear = LocalDate.now().minusDays(400).toString()
        val (total, entries) = buildMissedDailyDeductions(lastYear, 50.0)
        assertEquals(365, entries.size)
        assertEquals(365 * 50.0, total, 0.001)
        assertTrue(entries.all { it.id > 0L && !it.isIncome && it.amount == 50.0 })
        assertEquals(365, entries.map { it.id }.toSet().size)
        assertTrue(nextPositiveId() > 0L)
    }

    @Test
    fun advanceDueEpochDay_handlesMonthEndCorrectly() {
        val jan31 = LocalDate.of(2026, 1, 31).toEpochDay()
        val next = LocalDate.ofEpochDay(advanceDueEpochDay(jan31, RecurringFrequency.MONTHLY))
        assertEquals(LocalDate.of(2026, 2, 28), next)
    }

    @Test
    fun csvExportAndImport_isDeterministicAndSafeAgainstFormulaInjection() {
        val zone = ZoneId.systemDefault()
        val ts = LocalDate.of(2026, 12, 8).atTime(9, 30).atZone(zone).toInstant().toEpochMilli()
        val original = listOf(
            ExpenseLog(10L, "=SUM(A1:A2)", 125.50, "Food", ts, isIncome = false),
            ExpenseLog(11L, "Coffee", 125.50, "Food", ts, isIncome = false),
            ExpenseLog(12L, "Coffee", 125.50, "Food", ts, isIncome = false),
            ExpenseLog(13L, "Bonus", 500.00, "Cash In", ts, isIncome = true)
        )

        val csv = exportExpensesCsv(original)
        assertTrue(csv.contains("'=SUM(A1:A2)"))

        val parsed1 = parseExpensesCsv("test.csv", csv).getOrThrow()
        val parsed2 = parseExpensesCsv("test.csv", csv).getOrThrow()

        assertEquals(4, parsed1.entries.size)
        assertEquals("=SUM(A1:A2)", parsed1.entries[0].title)
        assertEquals(123.50, parsed1.netBalanceDelta, 0.001)
        assertEquals(parsed1.entries.map { it.id }, parsed2.entries.map { it.id })
        assertNotEquals(parsed1.entries[1].id, parsed1.entries[2].id)
        assertTrue(parsed1.entries.all { it.id > 0L })
    }

    @Test
    fun parseExpensesCsv_handlesCashOutCurrencyAndQuotedHeaders() {
        val raw = """
            "Date","Type","Category","Title","Amount"
            2026-12-08T14:30:00,Cash Out,Food,Snack,"-₱1,045.00"
            12/8/2026,Deposit,Cash In,Refund,"PHP 2,500.00"
            12/8/2026,Debit,Bills,Water,"(320.50)"
        """.trimIndent()

        val parsed = parseExpensesCsv("mixed.csv", raw).getOrThrow()
        assertEquals(3, parsed.entries.size)
        assertFalse(parsed.entries[0].isIncome)
        assertEquals(1045.00, parsed.entries[0].amount, 0.001)
        assertTrue(parsed.entries[1].isIncome)
        assertEquals(2500.00, parsed.entries[1].amount, 0.001)
        assertFalse(parsed.entries[2].isIncome)
        assertEquals(320.50, parsed.entries[2].amount, 0.001)
        assertEquals(1134.50, parsed.netBalanceDelta, 0.001)
    }

    @Test
    fun buildTrackerUiState_computesCategoryAndSearchBanner() {
        val ts = LocalDate.of(2026, 12, 8).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val logs = listOf(
            ExpenseLog(1L, "Coffee", 120.0, "Food", ts, isIncome = false),
            ExpenseLog(2L, "Bus Fare", 50.0, "Fare", ts, isIncome = false),
            ExpenseLog(3L, "Salary", 1000.0, "Cash In", ts, isIncome = true)
        )
        val state = buildTrackerUiState(
            list = logs,
            isDarkMode = true,
            totalBalance = 830.0,
            dailyDeduction = 0.0,
            monthlyBudget = 0.0,
            catBudgets = emptyMap(),
            bills = emptyList(),
            rules = emptyMap(),
            filter = FilterState(selectedFilter = "Food")
        )
        assertEquals(1, state.filteredExpenses.size)
        assertEquals("Filter: Food", state.activeBannerInfo?.first)
        assertEquals(120.0, state.activeBannerInfo?.second?.first ?: 0.0, 0.001)
        assertEquals(0.0, state.activeBannerInfo?.second?.second ?: 0.0, 0.001)
    }

    @Test
    fun nextPositiveId_isStrictlyMonotonicAcrossRapidCalls() {
        val ids = (1..1_000).map { nextPositiveId() }
        assertTrue(ids.all { it > 0L })
        assertEquals(1_000, ids.toSet().size)
        assertTrue(ids.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun nextDueEpochDay_preservesMonthEndAnchorWithoutDrift() {
        val jan31 = LocalDate.of(2027, 1, 31).toEpochDay()
        val feb = nextDueEpochDay(jan31, jan31, RecurringFrequency.MONTHLY)
        val mar = nextDueEpochDay(jan31, feb, RecurringFrequency.MONTHLY)
        val apr = nextDueEpochDay(jan31, mar, RecurringFrequency.MONTHLY)
        assertEquals(LocalDate.of(2027, 2, 28), LocalDate.ofEpochDay(feb))
        assertEquals(LocalDate.of(2027, 3, 31), LocalDate.ofEpochDay(mar))
        assertEquals(LocalDate.of(2027, 4, 30), LocalDate.ofEpochDay(apr))
    }

    @Test
    fun buildUpcomingBillDates_respectsDurationAndCompletion() {
        val jan4 = LocalDate.of(2027, 1, 4).toEpochDay()
        val bill = RecurringBill(
            id = 1L,
            title = "Installment",
            amount = 1500.0,
            category = "Bills",
            frequency = RecurringFrequency.MONTHLY,
            nextDueEpochDay = jan4,
            enabled = true,
            durationMonths = 3,
            paidCount = 0,
            autoListMonthly = true,
            anchorEpochDay = jan4
        )
        val (upcoming, hidden) = buildUpcomingBillDates(bill)
        assertEquals(3, upcoming.size)
        assertEquals(0, hidden)
        assertEquals(LocalDate.of(2027, 1, 4), LocalDate.ofEpochDay(upcoming[0].epochDay))
        assertEquals(LocalDate.of(2027, 2, 4), LocalDate.ofEpochDay(upcoming[1].epochDay))
        assertEquals(LocalDate.of(2027, 3, 4), LocalDate.ofEpochDay(upcoming[2].epochDay))
        assertFalse(isBillCompleted(bill))
        assertTrue(isBillCompleted(bill.copy(paidCount = 3)))
    }

    @Test
    fun isBillCompleted_handlesDailyAndWeeklyDurationInMonths() {
        val jan4 = LocalDate.of(2027, 1, 4).toEpochDay()
        val feb3 = LocalDate.of(2027, 2, 3).toEpochDay()
        val feb4 = LocalDate.of(2027, 2, 4).toEpochDay()
        assertFalse(isBillCompleted(RecurringFrequency.WEEKLY, jan4, feb3, durationMonths = 1, paidCount = 4))
        assertTrue(isBillCompleted(RecurringFrequency.WEEKLY, jan4, feb4, durationMonths = 1, paidCount = 5))
    }
}
