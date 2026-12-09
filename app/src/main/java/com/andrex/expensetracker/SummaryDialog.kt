package com.andrex.expensetracker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategorySummaryDialog(
    expenses: List<ExpenseLog>,
    initialMonthKey: String?,
    onDismiss: () -> Unit
) {
    val periods = remember(initialMonthKey) {
        buildList {
            if (initialMonthKey != null) add("SELECTED_MONTH" to formatDisplayMonthKey(initialMonthKey))
            add("MONTH" to "This Month")
            add("WEEK" to "This Week")
            add("TODAY" to "Today")
            add("ALL" to "All Time")
        }
    }
    var selectedPeriod by remember(initialMonthKey) {
        mutableStateOf(if (initialMonthKey != null) "SELECTED_MONTH" else "MONTH")
    }
    var chartType by remember { mutableStateOf(ChartType.DONUT) }

    val scopedLogs = remember(expenses, selectedPeriod, initialMonthKey) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val weekDate = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekStart = weekDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val weekEnd = weekDate.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthDate = today.withDayOfMonth(1)
        val monthStart = monthDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val monthEnd = monthDate.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        when (selectedPeriod) {
            "SELECTED_MONTH" -> expenses.filter { toMonthKey(it.timestamp) == initialMonthKey }
            "TODAY" -> expenses.filter { it.timestamp >= dayStart && it.timestamp < dayEnd }
            "WEEK" -> expenses.filter { it.timestamp >= weekStart && it.timestamp < weekEnd }
            "MONTH" -> expenses.filter { it.timestamp >= monthStart && it.timestamp < monthEnd }
            else -> expenses
        }
    }

    val categoryTotals = remember(scopedLogs) { computeCategoryTotals(scopedLogs) }
    val monthlyTrends = remember(expenses) { computeMonthlyTrends(expenses) }
    val totalSpent = remember(categoryTotals) { categoryTotals.sumOf { it.second } }
    val totalAdded = remember(scopedLogs) { scopedLogs.filter { it.isIncome }.sumOf { it.amount } }
    val netFlow = totalAdded - totalSpent
    val isCashInOnly = totalSpent <= 0.005 && totalAdded > 0.005
    val chartItems = remember(categoryTotals, totalSpent, totalAdded) {
        when {
            totalSpent > 0.005 -> categoryTotals
            totalAdded > 0.005 -> listOf("Cash In" to totalAdded)
            else -> emptyList()
        }
    }
    val chartTotal = if (totalSpent > 0.005) totalSpent else totalAdded
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val neutralColor = MaterialTheme.colorScheme.onSurface

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spending Summary") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (chartType != ChartType.TREND) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        periods.forEach { (key, label) ->
                            FilterChip(selected = selectedPeriod == key, onClick = { selectedPeriod = key }, label = { Text(label) })
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ChartType.entries.forEach { mode ->
                        FilterChip(
                            selected = chartType == mode,
                            onClick = { chartType = mode },
                            label = { Text(mode.label, maxLines = 1, softWrap = false) }
                        )
                    }
                }

                if (chartType == ChartType.TREND) {
                    MonthlyTrendView(trends = monthlyTrends, trackColor = trackColor)
                } else if (chartItems.isEmpty() || chartTotal <= 0.005) {
                    EmptyChartState(chartType = chartType, trackColor = trackColor)
                } else {
                    if (chartType == ChartType.DONUT || chartType == ChartType.PIE) {
                        CircularSummaryChart(chartItems, chartTotal, chartType == ChartType.DONUT, isCashInOnly, trackColor)
                    }
                    val maxAmount = chartItems.first().second.coerceAtLeast(0.01)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        chartItems.forEach { (category, amount) ->
                            val pct = (amount / chartTotal) * 100.0
                            val barFraction = (amount / maxAmount).toFloat().coerceIn(0f, 1f)
                            val color = categoryColor(category)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(color))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(category, fontWeight = FontWeight.Medium)
                                    }
                                    Text(String.format(Locale.US, "₱%,.2f (%.1f%%)", amount, pct), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                                if (chartType == ChartType.BAR) {
                                    Box(modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(trackColor)) {
                                        Box(modifier = Modifier.fillMaxWidth(barFraction).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(color))
                                    }
                                }
                            }
                        }
                    }
                    if (isCashInOnly) {
                        Text(
                            text = "No expenses logged yet—showing Cash In.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider()
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SummaryTotalColumn("Cash In", if (totalAdded > 0.005) String.format(Locale.US, "+₱%,.2f", totalAdded) else "₱0.00", if (totalAdded > 0.005) GreenPositive else neutralColor, Alignment.Start)
                    SummaryTotalColumn("Spent", if (totalSpent > 0.005) String.format(Locale.US, "-₱%,.2f", totalSpent) else "₱0.00", if (totalSpent > 0.005) RedExpense else neutralColor, Alignment.CenterHorizontally)
                    SummaryTotalColumn(
                        label = "Net",
                        value = when {
                            netFlow > 0.005 -> String.format(Locale.US, "+₱%,.2f", netFlow)
                            netFlow < -0.005 -> String.format(Locale.US, "-₱%,.2f", abs(netFlow))
                            else -> "₱0.00"
                        },
                        color = when {
                            netFlow > 0.005 -> GreenPositive
                            netFlow < -0.005 -> RedExpense
                            else -> neutralColor
                        },
                        alignment = Alignment.End,
                        bold = true
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
