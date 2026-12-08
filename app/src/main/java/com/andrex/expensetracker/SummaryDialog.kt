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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

private enum class ChartType(val label: String) {
    DONUT("Donut"),
    PIE("Pie"),
    BAR("Bar")
}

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
    val isCashInOnly = totalSpent <= 0.0 && totalAdded > 0.0
    val chartItems = remember(categoryTotals, totalSpent, totalAdded) {
        when {
            totalSpent > 0.0 -> categoryTotals
            totalAdded > 0.0 -> listOf("Cash In" to totalAdded)
            else -> emptyList()
        }
    }
    val chartTotal = if (totalSpent > 0.0) totalSpent else totalAdded
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spending Summary") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChartType.entries.forEach { mode ->
                        FilterChip(
                            selected = chartType == mode,
                            onClick = { chartType = mode },
                            label = {
                                Text(
                                    text = mode.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (chartItems.isEmpty() || chartTotal <= 0.0) {
                    EmptyChartState(chartType = chartType, trackColor = trackColor)
                } else {
                    if (chartType == ChartType.DONUT || chartType == ChartType.PIE) {
                        CircularSummaryChart(
                            items = chartItems,
                            total = chartTotal,
                            isDonut = chartType == ChartType.DONUT,
                            isCashInOnly = isCashInOnly,
                            trackColor = trackColor
                        )
                    }

                    val maxAmount = chartItems.first().second.coerceAtLeast(0.01)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        chartItems.forEach { (category, amount) ->
                            val pct = (amount / chartTotal) * 100.0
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
                                if (chartType == ChartType.BAR) {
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

                    if (isCashInOnly) {
                        Text(
                            text = "No expenses logged yet—showing Cash In. Add an expense on the home screen to see spending categories.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryTotalColumn("Cash In", String.format(Locale.US, "+₱%,.2f", totalAdded), GreenPositive, Alignment.Start)
                    SummaryTotalColumn("Spent", String.format(Locale.US, "-₱%,.2f", totalSpent), RedExpense, Alignment.CenterHorizontally)
                    SummaryTotalColumn(
                        label = "Net",
                        value = String.format(Locale.US, "%s₱%,.2f", if (netFlow >= 0.0) "+" else "-", abs(netFlow)),
                        color = if (netFlow >= 0.0) GreenPositive else RedExpense,
                        alignment = Alignment.End,
                        bold = true
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun CircularSummaryChart(
    items: List<Pair<String, Double>>,
    total: Double,
    isDonut: Boolean,
    isCashInOnly: Boolean,
    trackColor: Color
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(168.dp)) {
            if (isDonut) {
                val strokePx = 28.dp.toPx()
                val diameter = size.minDimension - strokePx
                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                drawCircle(color = trackColor, radius = diameter / 2f, style = Stroke(width = strokePx))
                if (items.size == 1) {
                    drawCircle(
                        color = categoryColor(items.first().first),
                        radius = diameter / 2f,
                        style = Stroke(width = strokePx)
                    )
                } else {
                    var startAngle = -90f
                    items.forEach { (category, amount) ->
                        val sweep = ((amount / total) * 360.0).toFloat()
                        drawArc(
                            color = categoryColor(category),
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                        )
                        startAngle += sweep
                    }
                }
            } else {
                val diameter = size.minDimension
                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                if (items.size == 1) {
                    drawCircle(color = categoryColor(items.first().first), radius = diameter / 2f)
                } else {
                    var startAngle = -90f
                    items.forEach { (category, amount) ->
                        val sweep = ((amount / total) * 360.0).toFloat()
                        drawArc(
                            color = categoryColor(category),
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = topLeft,
                            size = Size(diameter, diameter)
                        )
                        startAngle += sweep
                    }
                }
            }
        }
        if (isDonut) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isCashInOnly) "Cash In" else "Total Spent",
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = String.format(Locale.US, "₱%,.2f", total),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isCashInOnly) GreenPositive else RedExpense
                )
            }
        }
    }
}

@Composable
private fun EmptyChartState(chartType: ChartType, trackColor: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (chartType == ChartType.BAR) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(trackColor)
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(132.dp)) {
                    if (chartType == ChartType.DONUT) {
                        val strokePx = 22.dp.toPx()
                        drawCircle(
                            color = trackColor,
                            radius = (size.minDimension - strokePx) / 2f,
                            style = Stroke(width = strokePx)
                        )
                    } else {
                        drawCircle(color = trackColor, radius = size.minDimension / 2f)
                    }
                }
                Text("₱0.00", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            text = "No expenses recorded for this period yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SummaryTotalColumn(
    label: String,
    value: String,
    color: Color,
    alignment: Alignment.Horizontal,
    bold: Boolean = false
) {
    Column(horizontalAlignment = alignment) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(
            text = value,
            color = color,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
