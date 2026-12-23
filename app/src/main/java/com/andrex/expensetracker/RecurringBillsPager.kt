package com.andrex.expensetracker

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private enum class BillSection(val label: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Done")
}

@Composable
internal fun RecurringBillsPagerSection(
    activeBills: List<RecurringBill>,
    pausedBills: List<RecurringBill>,
    completedBills: List<RecurringBill>,
    onEditBill: (RecurringBill) -> Unit,
    onToggleBill: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (Long) -> Unit
) {
    val availableSections = buildList {
        if (activeBills.isNotEmpty()) add(BillSection.ACTIVE)
        if (pausedBills.isNotEmpty()) add(BillSection.PAUSED)
        if (completedBills.isNotEmpty()) add(BillSection.COMPLETED)
    }
    if (availableSections.isEmpty()) {
        Text("No recurring bills yet.", style = MaterialTheme.typography.bodySmall)
        return
    }

    var selectedSection by remember { mutableStateOf(availableSections.first()) }
    LaunchedEffect(availableSections) {
        if (selectedSection !in availableSections) selectedSection = availableSections.first()
    }
    val effectiveSection = if (selectedSection in availableSections) selectedSection else availableSections.first()
    val sectionBills = when (effectiveSection) {
        BillSection.ACTIVE -> activeBills
        BillSection.PAUSED -> pausedBills
        BillSection.COMPLETED -> completedBills
    }
    val accentColor = when (effectiveSection) {
        BillSection.ACTIVE -> MaterialTheme.colorScheme.primary
        BillSection.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
        BillSection.COMPLETED -> GreenPositive
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (availableSections.size > 1) {
            val selectedTabIndex = availableSections.indexOf(effectiveSection).coerceAtLeast(0)
            TabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                availableSections.forEach { section ->
                    val count = when (section) {
                        BillSection.ACTIVE -> activeBills.size
                        BillSection.PAUSED -> pausedBills.size
                        BillSection.COMPLETED -> completedBills.size
                    }
                    Tab(
                        selected = effectiveSection == section,
                        onClick = { selectedSection = section },
                        text = {
                            Text(
                                text = "${section.label} ($count)",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        } else {
            val singleTitle = if (effectiveSection == BillSection.COMPLETED) "Completed" else effectiveSection.label
            Text(
                text = "$singleTitle Bills (${sectionBills.size})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accentColor
            )
        }

        key(effectiveSection) {
            BillSwipePager(
                bills = sectionBills,
                accentColor = accentColor,
                onEditBill = onEditBill,
                onToggleBill = onToggleBill,
                onDeleteBill = onDeleteBill
            )
        }
    }
}

@Composable
private fun BillSwipePager(
    bills: List<RecurringBill>,
    accentColor: Color,
    onEditBill: (RecurringBill) -> Unit,
    onToggleBill: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (Long) -> Unit
) {
    if (bills.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { bills.size })
    val scope = rememberCoroutineScope()

    LaunchedEffect(bills.size) {
        val maxIdx = (bills.size - 1).coerceAtLeast(0)
        if (pagerState.currentPage > maxIdx) pagerState.scrollToPage(maxIdx)
    }

    val currentIndex = pagerState.currentPage.coerceIn(0, bills.lastIndex)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (bills.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage((currentIndex - 1).coerceAtLeast(0)) }
                    },
                    enabled = currentIndex > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous Bill")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Bill ${currentIndex + 1} of ${bills.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor
                    )
                    Text(
                        text = "Swipe left or right",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch { pagerState.animateScrollToPage((currentIndex + 1).coerceAtMost(bills.lastIndex)) }
                    },
                    enabled = currentIndex < bills.lastIndex,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next Bill")
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
            key = { idx -> bills.getOrNull(idx)?.id ?: (-idx.toLong() - 1L) },
            modifier = Modifier.fillMaxWidth().animateContentSize()
        ) { page ->
            val bill = bills.getOrNull(page) ?: return@HorizontalPager
            Box(modifier = Modifier.fillMaxWidth()) {
                RecurringBillCard(
                    bill = bill,
                    onEdit = { onEditBill(bill) },
                    onToggle = { onToggleBill(bill, it) },
                    onDelete = { onDeleteBill(bill.id) }
                )
            }
        }

        if (bills.size in 2..10) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(bills.size) { idx ->
                    val selected = idx == currentIndex
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(if (selected) 16.dp else 6.dp)
                            .clip(if (selected) RoundedCornerShape(3.dp) else CircleShape)
                            .background(
                                if (selected) accentColor
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                            )
                    )
                }
            }
        }
    }
}
