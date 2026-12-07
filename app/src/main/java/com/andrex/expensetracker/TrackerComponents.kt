package com.andrex.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale

private val GreenPositive = Color(0xFF22C55E)
private val RedExpense = Color(0xFFEF4444)

@Composable
internal fun BalanceSummaryCard(
    totalBalance: Double,
    periodTotals: Triple<Double, Double, Double>
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Current Balance", style = MaterialTheme.typography.labelMedium)
            Text(
                text = String.format(Locale.US, "₱%,.2f", totalBalance),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = if (totalBalance >= 0.0) GreenPositive else RedExpense
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PeriodStat("Today", periodTotals.first, Alignment.Start)
                PeriodStat("This Week", periodTotals.second, Alignment.CenterHorizontally)
                PeriodStat("This Month", periodTotals.third, Alignment.End)
            }
        }
    }
}

@Composable
private fun PeriodStat(label: String, amount: Double, alignment: Alignment.Horizontal) {
    Column(horizontalAlignment = alignment) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(
            text = String.format(Locale.US, "-₱%,.2f", amount),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = RedExpense
        )
    }
}

@Composable
internal fun QuickEntryRow(
    itemTitle: String,
    itemAmount: String,
    onTitleChange: (String) -> Unit,
    onAmountChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = itemTitle,
            onValueChange = onTitleChange,
            label = { Text("Item") },
            singleLine = true,
            modifier = Modifier.weight(1.3f)
        )
        OutlinedTextField(
            value = itemAmount,
            onValueChange = { raw ->
                if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                    onAmountChange(raw)
                }
            },
            label = { Text("₱") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(0.9f)
        )
        FilledIconButton(onClick = onSubmit) {
            Icon(Icons.Default.Add, contentDescription = "Add Expense")
        }
    }
}

@Composable
internal fun DateFilterBanner(
    activeKey: String,
    totals: Pair<Double, Double>,
    onClear: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Date Filter: ${formatDisplayDateKey(activeKey)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = String.format(Locale.US, "Spent: -₱%,.2f  •  Added: +₱%,.2f", totals.first, totals.second),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, contentDescription = "Clear Date Filter")
            }
        }
    }
}

@Composable
internal fun CategoryFilterRow(
    selectedFilter: String,
    onSelectFilter: (String) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(listOf("All") + CATEGORIES) { cat ->
            FilterChip(
                selected = selectedFilter == cat,
                onClick = { onSelectFilter(cat) },
                label = { Text(cat) }
            )
        }
    }
}

@Composable
internal fun ExpenseLogsList(
    filteredExpenses: List<ExpenseLog>,
    selectedDateKey: String?,
    onEditClick: (ExpenseLog) -> Unit
) {
    if (filteredExpenses.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            val emptyMsg = selectedDateKey?.let {
                "No logs recorded on ${formatDisplayDateKey(it)}."
            } ?: "No logs found."
            Text(
                text = emptyMsg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items = filteredExpenses, key = { it.id }) { entry ->
            val amountColor = if (entry.isIncome) GreenPositive else RedExpense
            val amountPrefix = if (entry.isIncome) "+₱" else "-₱"
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${entry.category} • ${formatDate(entry.timestamp)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "$amountPrefix%,.2f", entry.amount),
                        fontWeight = FontWeight.Bold,
                        color = amountColor,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    IconButton(onClick = { onEditClick(entry) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit")
                    }
                }
            }
        }
    }
}
