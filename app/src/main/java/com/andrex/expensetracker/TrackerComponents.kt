package com.andrex.expensetracker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

internal val GreenPositive = Color(0xFF22C55E)
internal val RedExpense = Color(0xFFEF4444)

internal fun categoryColor(category: String): Color = when (category) {
    "Food" -> Color(0xFFF97316)
    "Fare" -> Color(0xFF3B82F6)
    "Bills" -> Color(0xFFEF4444)
    "Shopping" -> Color(0xFFA855F7)
    "Load" -> Color(0xFF14B8A6)
    "Cash In" -> GreenPositive
    else -> Color(0xFF64748B)
}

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
internal fun SearchAndMonthBar(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    selectedMonthKey: String?,
    availableMonths: List<String>,
    onSelectMonth: (String?) -> Unit
) {
    var monthMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search logs...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )

        Box {
            OutlinedButton(
                onClick = { monthMenuExpanded = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp)
            ) {
                Icon(
                    Icons.Default.CalendarMonth,
                    contentDescription = "Select Month",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = selectedMonthKey?.let { formatDisplayMonthKey(it) } ?: "Month",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            DropdownMenu(
                expanded = monthMenuExpanded,
                onDismissRequest = { monthMenuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "All Months",
                            fontWeight = if (selectedMonthKey == null) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        onSelectMonth(null)
                        monthMenuExpanded = false
                    }
                )
                if (availableMonths.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("No recorded months yet") },
                        enabled = false,
                        onClick = {}
                    )
                } else {
                    availableMonths.forEach { key ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    formatDisplayMonthKey(key),
                                    fontWeight = if (selectedMonthKey == key) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                onSelectMonth(key)
                                monthMenuExpanded = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ActiveFilterBanner(
    label: String,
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
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = String.format(Locale.US, "Spent: -₱%,.2f  •  Added: +₱%,.2f", totals.first, totals.second),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, contentDescription = "Clear Filter")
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
    emptyMessage: String,
    onEditClick: (ExpenseLog) -> Unit
) {
    if (filteredExpenses.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emptyMessage,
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
        items(
            items = filteredExpenses,
            key = { it.id },
            contentType = { it.isIncome }
        ) { entry ->
            val amountColor = if (entry.isIncome) GreenPositive else RedExpense
            val amountPrefix = if (entry.isIncome) "+₱" else "-₱"
            val dotColor = if (entry.isIncome) GreenPositive else categoryColor(entry.category)
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            entry.title,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
