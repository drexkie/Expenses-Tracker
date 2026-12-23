package com.andrex.expensetracker

import java.time.LocalDate

internal fun resolvedAnchorDay(anchorEpochDay: Long, fallbackEpochDay: Long): Long =
    if (anchorEpochDay > 0L) anchorEpochDay else fallbackEpochDay

internal fun nextDueEpochDay(
    anchorEpochDay: Long,
    currentDueEpochDay: Long,
    frequency: RecurringFrequency
): Long = when (frequency) {
    RecurringFrequency.DAILY -> LocalDate.ofEpochDay(currentDueEpochDay).plusDays(1).toEpochDay()
    RecurringFrequency.WEEKLY -> LocalDate.ofEpochDay(currentDueEpochDay).plusWeeks(1).toEpochDay()
    RecurringFrequency.MONTHLY -> {
        val anchor = LocalDate.ofEpochDay(resolvedAnchorDay(anchorEpochDay, currentDueEpochDay))
        val current = LocalDate.ofEpochDay(currentDueEpochDay)
        val monthDiff = (current.year - anchor.year) * 12L + (current.monthValue - anchor.monthValue)
        if (monthDiff >= 0L) anchor.plusMonths(monthDiff + 1L).toEpochDay()
        else current.plusMonths(1L).toEpochDay()
    }
}

internal fun isBillCompleted(
    frequency: RecurringFrequency,
    anchorEpochDay: Long,
    nextDueEpochDay: Long,
    durationMonths: Int,
    paidCount: Int
): Boolean {
    if (durationMonths <= 0) return false
    return if (frequency == RecurringFrequency.MONTHLY) {
        paidCount >= durationMonths
    } else {
        val anchor = LocalDate.ofEpochDay(resolvedAnchorDay(anchorEpochDay, nextDueEpochDay))
        nextDueEpochDay >= anchor.plusMonths(durationMonths.toLong()).toEpochDay()
    }
}

internal fun isBillCompleted(bill: RecurringBill): Boolean = isBillCompleted(
    frequency = bill.frequency,
    anchorEpochDay = bill.anchorEpochDay,
    nextDueEpochDay = bill.nextDueEpochDay,
    durationMonths = bill.durationMonths,
    paidCount = bill.paidCount
)

internal fun billEndEpochDay(bill: RecurringBill): Long? {
    if (bill.durationMonths <= 0) return null
    val anchorDay = resolvedAnchorDay(bill.anchorEpochDay, bill.nextDueEpochDay)
    val anchor = LocalDate.ofEpochDay(anchorDay)
    return if (bill.frequency == RecurringFrequency.MONTHLY) {
        val remaining = (bill.durationMonths - bill.paidCount).coerceAtLeast(0)
        if (remaining == 0) return bill.nextDueEpochDay
        var cursor = bill.nextDueEpochDay
        repeat(remaining - 1) {
            cursor = nextDueEpochDay(anchorDay, cursor, RecurringFrequency.MONTHLY)
        }
        cursor
    } else {
        anchor.plusMonths(bill.durationMonths.toLong()).minusDays(1).toEpochDay()
    }
}

internal fun buildUpcomingBillDates(
    bill: RecurringBill,
    maxPreviewCount: Int = 12
): Pair<List<UpcomingBillOccurrence>, Int> {
    if (isBillCompleted(bill) || bill.frequency != RecurringFrequency.MONTHLY) {
        return emptyList<UpcomingBillOccurrence>() to 0
    }
    val anchorDay = resolvedAnchorDay(bill.anchorEpochDay, bill.nextDueEpochDay)
    val totalRemaining = if (bill.durationMonths > 0) {
        (bill.durationMonths - bill.paidCount).coerceAtLeast(0)
    } else {
        maxPreviewCount
    }
    val showCount = totalRemaining.coerceAtMost(maxPreviewCount)
    val list = ArrayList<UpcomingBillOccurrence>(showCount)
    var cursor = bill.nextDueEpochDay
    for (i in 0 until showCount) {
        list.add(UpcomingBillOccurrence(cycleNumber = bill.paidCount + i + 1, epochDay = cursor))
        cursor = nextDueEpochDay(anchorDay, cursor, RecurringFrequency.MONTHLY)
    }
    val hiddenCount = if (bill.durationMonths > 0) (totalRemaining - showCount).coerceAtLeast(0) else 0
    return list to hiddenCount
}

internal fun formatBillDurationSummary(bill: RecurringBill): String {
    if (bill.durationMonths <= 0) return "Ongoing (auto-renews)"
    if (isBillCompleted(bill)) {
        return if (bill.frequency == RecurringFrequency.MONTHLY) {
            "Completed (${bill.paidCount}/${bill.durationMonths} mo)"
        } else {
            "Completed (${bill.durationMonths} mo)"
        }
    }
    val endLabel = billEndEpochDay(bill)?.let { " • Ends ${formatEpochDay(it)}" }.orEmpty()
    return if (bill.frequency == RecurringFrequency.MONTHLY) {
        val left = (bill.durationMonths - bill.paidCount).coerceAtLeast(0)
        "${bill.paidCount}/${bill.durationMonths} mo paid ($left left)$endLabel"
    } else {
        "${bill.durationMonths} mo duration$endLabel"
    }
}

internal fun buildFormDurationPreview(
    frequency: RecurringFrequency,
    firstDueEpochDay: Long,
    durationMonths: Int
): String {
    if (durationMonths <= 0) {
        return if (frequency == RecurringFrequency.MONTHLY) {
            "Ongoing: auto-adds next month on the same day each month."
        } else {
            "Ongoing: repeats automatically until paused or deleted."
        }
    }
    val start = LocalDate.ofEpochDay(firstDueEpochDay)
    return if (frequency == RecurringFrequency.MONTHLY) {
        val last = start.plusMonths((durationMonths - 1).toLong())
        "$durationMonths monthly ${if (durationMonths == 1) "bill" else "bills"} • Last due ${formatEpochDay(last.toEpochDay())}"
    } else {
        val last = start.plusMonths(durationMonths.toLong()).minusDays(1)
        "Active for $durationMonths ${if (durationMonths == 1) "month" else "months"} • Ends ${formatEpochDay(last.toEpochDay())}"
    }
}
