package com.andrex.expensetracker

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Locale

internal val GreenPositive = Color(0xFF22C55E)
internal val RedExpense = Color(0xFFEF4444)
internal val AmberWarning = Color(0xFFF59E0B)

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
    periodTotals: Triple<Double, Double, Double>,
    monthlyBudget: Double,
    monthSpent: Double,
    categoryBudgets: Map<String, Double>,
    categorySpentThisMonth: Map<String, Double>,
    dailyDeduction: Double,
    activeBillsCount: Int,
    onOpenBudgets: () -> Unit,
    onOpenBills: () -> Unit
) {
    val neutral = MaterialTheme.colorScheme.onSurface
    val (balText, balColor) = when {
        totalBalance > 0.005 -> String.format(Locale.US, "₱%,.2f", totalBalance) to GreenPositive
        totalBalance < -0.005 -> String.format(Locale.US, "-₱%,.2f", -totalBalance) to RedExpense
        else -> "₱0.00" to neutral
    }
    val overCapCount = categoryBudgets.count { (cat, cap) -> cap > 0.0 && (categorySpentThisMonth[cat] ?: 0.0) > cap }
    val nearCapCount = categoryBudgets.count { (cat, cap) ->
        val spent = categorySpentThisMonth[cat] ?: 0.0
        cap > 0.0 && spent <= cap && spent >= cap * 0.8
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column {
                    Text("Current Balance", style = MaterialTheme.typography.labelMedium)
                    Text(text = balText, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = balColor)
                }
                val badgeText = when {
                    overCapCount > 0 -> "$overCapCount Cap Exceeded"
                    nearCapCount > 0 -> "$nearCapCount Cap ≥80%"
                    categoryBudgets.isNotEmpty() -> "Category Caps (${categoryBudgets.size})"
                    else -> "Category Caps"
                }
                val badgeColor = when {
                    overCapCount > 0 -> RedExpense
                    nearCapCount > 0 -> AmberWarning
                    else -> MaterialTheme.colorScheme.primary
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor,
                    modifier = Modifier.clickable(onClick = onOpenBudgets).padding(vertical = 2.dp)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PeriodStat("Today", periodTotals.first, Alignment.Start)
                PeriodStat("This Week", periodTotals.second, Alignment.CenterHorizontally)
                PeriodStat("This Month", periodTotals.third, Alignment.End)
            }
            if (monthlyBudget > 0.0) {
                val ratio = (monthSpent / monthlyBudget).toFloat().coerceIn(0f, 1f)
                val barColor = when {
                    monthSpent > monthlyBudget -> RedExpense
                    ratio >= 0.8f -> AmberWarning
                    else -> GreenPositive
                }
                Spacer(modifier = Modifier.height(10.dp))
                Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenBudgets)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Monthly Budget", style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = String.format(Locale.US, "₱%,.2f / ₱%,.2f", monthSpent, monthlyBudget),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = barColor
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        color = barColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                    )
                }
            }
            if (dailyDeduction > 0.0 || activeBillsCount > 0) {
                val autoSummary = buildList {
                    if (dailyDeduction > 0.0) add(String.format(Locale.US, "Daily Auto: -₱%,.2f", dailyDeduction))
                    if (activeBillsCount > 0) add("$activeBillsCount Active ${if (activeBillsCount == 1) "Bill" else "Bills"}")
                }.joinToString("  •  ")
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = autoSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenBills)
                )
            }
        }
    }
}

@Composable
private fun PeriodStat(label: String, amount: Double, alignment: Alignment.Horizontal) {
    val (text, color) = when {
        amount > 0.005 -> String.format(Locale.US, "+₱%,.2f", amount) to GreenPositive
        amount < -0.005 -> String.format(Locale.US, "-₱%,.2f", -amount) to RedExpense
        else -> "₱0.00" to MaterialTheme.colorScheme.onSurface
    }
    Column(horizontalAlignment = alignment) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(text = text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
internal fun QuickEntryRow(
    itemTitle: String,
    itemAmount: String,
    errorMessage: String?,
    titleFocusRequester: FocusRequester,
    onTitleChange: (String) -> Unit,
    onAmountChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.weight(1.3f).focusRequester(titleFocusRequester)
            )
            OutlinedTextField(
                value = itemAmount,
                onValueChange = { raw ->
                    if (raw.isEmpty() || raw.matches(AMOUNT_INPUT_REGEX)) onAmountChange(raw)
                },
                label = { Text("₱") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                modifier = Modifier.weight(0.9f)
            )
            FilledIconButton(onClick = onSubmit) {
                Icon(Icons.Default.Add, contentDescription = "Add Expense")
            }
        }
        if (errorMessage != null) Text(errorMessage, color = RedExpense, style = MaterialTheme.typography.labelSmall)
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
                Icon(Icons.Default.CalendarMonth, contentDescription = "Select Month", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = selectedMonthKey?.let { formatDisplayMonthKey(it) } ?: "Month", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = monthMenuExpanded, onDismissRequest = { monthMenuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text("All Months", fontWeight = if (selectedMonthKey == null) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { onSelectMonth(null); monthMenuExpanded = false }
                )
                if (availableMonths.isEmpty()) {
                    DropdownMenuItem(text = { Text("No recorded months yet") }, enabled = false, onClick = {})
                } else {
                    availableMonths.forEach { key ->
                        DropdownMenuItem(
                            text = { Text(formatDisplayMonthKey(key), fontWeight = if (selectedMonthKey == key) FontWeight.Bold else FontWeight.Normal) },
                            onClick = { onSelectMonth(key); monthMenuExpanded = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ActiveFilterBanner(label: String, totals: Pair<Double, Double>, onClear: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(text = String.format(Locale.US, "Spent: -₱%,.2f  •  Added: +₱%,.2f", totals.first, totals.second), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onClear) { Icon(Icons.Default.Close, contentDescription = "Clear Filter") }
        }
    }
}

@Composable
internal fun CategoryFilterRow(selectedFilter: String, onSelectFilter: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(listOf("All", "Cash In") + CATEGORIES) { cat ->
            FilterChip(selected = selectedFilter == cat, onClick = { onSelectFilter(cat) }, label = { Text(cat) })
        }
    }
}

@Composable
internal fun ExpenseLogsFeed(
    listState: LazyListState,
    filteredExpenses: List<ExpenseLog>,
    emptyMessage: String,
    modifier: Modifier = Modifier,
    onEditClick: (ExpenseLog) -> Unit,
    headerContent: LazyListScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val topEntryId = filteredExpenses.firstOrNull()?.id
    var lastTopId by remember { mutableStateOf<Long?>(null) }
    val showJumpToTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }

    LaunchedEffect(topEntryId) {
        if (topEntryId != null && lastTopId != null && topEntryId != lastTopId && listState.firstVisibleItemIndex > 2) {
            listState.animateScrollToItem(0)
        }
        lastTopId = topEntryId
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        headerContent()
        if (filteredExpenses.isEmpty()) {
            item(key = "empty_state") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text(emptyMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            item(key = "logs_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Recent Logs (${filteredExpenses.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (showJumpToTop) {
                        Text(
                            text = "Latest ↑",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { scope.launch { listState.animateScrollToItem(0) } }
                        )
                    }
                }
            }
            items(items = filteredExpenses, key = { it.id }, contentType = { it.isIncome }) { entry ->
                val amountColor = if (entry.isIncome) GreenPositive else RedExpense
                val amountPrefix = if (entry.isIncome) "+₱" else "-₱"
                val dotColor = if (entry.isIncome) GreenPositive else categoryColor(entry.category)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(dotColor))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(text = "${entry.category} • ${formatDate(entry.timestamp)}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            text = String.format(Locale.US, "$amountPrefix%,.2f", entry.amount),
                            fontWeight = FontWeight.Bold,
                            color = amountColor,
                            maxLines = 1,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        IconButton(onClick = { onEditClick(entry) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit")
                        }
                    }
                }
            }
        }
    }
}
