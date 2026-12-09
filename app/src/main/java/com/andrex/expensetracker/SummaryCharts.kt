package com.andrex.expensetracker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import java.util.Locale
import kotlin.math.abs

internal enum class ChartType(val label: String) {
    DONUT("Donut"),
    PIE("Pie"),
    BAR("Bar"),
    TREND("Trends")
}

@Composable
internal fun CircularSummaryChart(
    items: List<Pair<String, Double>>,
    total: Double,
    isDonut: Boolean,
    isCashInOnly: Boolean,
    trackColor: Color
) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(168.dp)) {
            if (isDonut) {
                val strokePx = 28.dp.toPx()
                val diameter = size.minDimension - strokePx
                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                drawCircle(color = trackColor, radius = diameter / 2f, style = Stroke(width = strokePx))
                if (items.size == 1) {
                    drawCircle(color = categoryColor(items.first().first), radius = diameter / 2f, style = Stroke(width = strokePx))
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
                Text(if (isCashInOnly) "Cash In" else "Total Spent", style = MaterialTheme.typography.labelSmall)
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
internal fun MonthlyTrendView(trends: List<MonthTrendPoint>, trackColor: Color) {
    val thisMonth = trends.lastOrNull()
    val prevMonth = trends.getOrNull(trends.lastIndex - 1)
    val deltaText = if (thisMonth != null && prevMonth != null && prevMonth.spent > 0.005) {
        val pct = ((thisMonth.spent - prevMonth.spent) / prevMonth.spent) * 100.0
        val dir = if (pct > 0) "+${String.format(Locale.US, "%.1f", pct)}%" else "${String.format(Locale.US, "%.1f", pct)}%"
        "Spend vs last month: $dir (${String.format(Locale.US, "₱%,.2f", abs(thisMonth.spent - prevMonth.spent))})"
    } else {
        "6-Month Cash In vs Spending"
    }
    val maxVal = trends.maxOfOrNull { maxOf(it.spent, it.added) }?.coerceAtLeast(1.0) ?: 1.0

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(deltaText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(GreenPositive))
                Text("Cash In", style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(RedExpense))
                Text("Spent", style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(132.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            trends.forEach { point ->
                val inFrac = (point.added / maxVal).toFloat().coerceIn(if (point.added > 0.0) 0.06f else 0.02f, 1f)
                val outFrac = (point.spent / maxVal).toFloat().coerceIn(if (point.spent > 0.0) 0.06f else 0.02f, 1f)
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Text(
                        text = if (point.spent >= 1000) String.format(Locale.US, "%.1fk", point.spent / 1000.0)
                        else String.format(Locale.US, "%.0f", point.spent),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                            Box(modifier = Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(trackColor.copy(alpha = 0.25f)))
                            Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(inFrac).clip(RoundedCornerShape(3.dp)).background(GreenPositive))
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                            Box(modifier = Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(trackColor.copy(alpha = 0.25f)))
                            Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(outFrac).clip(RoundedCornerShape(3.dp)).background(RedExpense))
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(point.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun EmptyChartState(chartType: ChartType, trackColor: Color) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (chartType == ChartType.BAR || chartType == ChartType.TREND) {
            Box(modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(trackColor))
        } else {
            Box(contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(132.dp)) {
                    if (chartType == ChartType.DONUT) {
                        val strokePx = 22.dp.toPx()
                        drawCircle(color = trackColor, radius = (size.minDimension - strokePx) / 2f, style = Stroke(width = strokePx))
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
internal fun SummaryTotalColumn(label: String, value: String, color: Color, alignment: Alignment.Horizontal, bold: Boolean = false) {
    Column(horizontalAlignment = alignment) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(text = value, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
    }
}
