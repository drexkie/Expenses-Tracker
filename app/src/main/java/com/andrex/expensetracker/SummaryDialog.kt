package com.andrex.expensetracker

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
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
    var useDonutChart by remember { mutableStateOf(true) }

    val scopedLogs = remember(expenses, selectedPeriod, initialMonthKey) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        when (selectedPeriod) {
            "SELECTED_MONTH" -> expenses.filter { toMonthKey(it.timestamp) == initialMonthKey }
            "TODAY" -> {
                val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
                expenses.filter { it.timestamp >= start }
            }
            "WEEK" -> {
                val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(zone).toInstant().toEpochMilli()
                expenses.filter { it.timestamp >= start }
            }
            "MONTH" -> {
                val start = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
                expenses.filter { it.timestamp >= start }
            }
            else -> expenses
        }
    }

    val categoryTotals = remember(scopedLogs) { computeCategoryTotals(scopedLogs) }
    val totalSpent = remember(categoryTotals) { categoryTotals.sumOf { it.second } }
    val totalAdded = remember(scopedLogs) { scopedLogs.filter { it.isIncome }.sumOf { it.amount } }
    val netFlow = totalAdded - totalSpent
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spending Summary") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    periods.forEach { (key, label) ->
                        FilterChip(
                            selected = selectedPeriod == key,
                            onClick = { selectedPeriod = key },
                            label = { Text(label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = useDonutChart,
                        onClick = { useDonutChart = true },
                        label = { Text("Donut Chart") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !useDonutChart,
                        onClick = { useDonutChart = false },
                        label = { Text("Bar Chart") },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (categoryTotals.isEmpty() || totalSpent <= 0.0) {
                    Text(
                        "No expenses recorded for this period.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    if (useDonutChart) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(168.dp)) {
                                val strokePx = 28.dp.toPx()
                                var startAngle = -90f
                                categoryTotals.forEach { (category, amount) ->
                                    val sweep = ((amount / totalSpent) * 360.0).toFloat()
                                    drawArc(
                                        color = categoryColor(category),
                                        startAngle = startAngle,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        topLeft = Offset(strokePx / 2f, strokePx / 2f),
                                        size = Size(size.width - strokePx, size.height - strokePx),
                                        style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                                    )
                                    startAngle += sweep
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Total Spent", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = String.format(Locale.US, "₱%,.2f", totalSpent),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = RedExpense
                                )
                            }
                        }
                    }

                    val maxAmount = categoryTotals.first().second
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        categoryTotals.forEach { (category, amount) ->
                            val pct = (amount / totalSpent) * 100.0
                            val barFraction = (amount / maxAmount).toFloat().coerceIn(0f, 1f)
                            val color = categoryColor(category)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(color)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(category, fontWeight = FontWeight.Medium)
                                    }
                                    Text(
                                        text = String.format(Locale.US, "₱%,.2f (%.1f%%)", amount, pct),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (!useDonutChart) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(trackColor)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(barFraction)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(color)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Cash In", style = MaterialTheme.typography.labelSmall)
                        Text(
                            String.format(Locale.US, "+₱%,.2f", totalAdded),
                            color = GreenPositive,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Spent", style = MaterialTheme.typography.labelSmall)
                        Text(
                            String.format(Locale.US, "-₱%,.2f", totalSpent),
                            color = RedExpense,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Net", style = MaterialTheme.typography.labelSmall)
                        Text(
                            String.format(Locale.US, "%s₱%,.2f", if (netFlow >= 0.0) "+" else "-", abs(netFlow)),
                            color = if (netFlow >= 0.0) GreenPositive else RedExpense,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
