package com.andrex.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun RecurringBillCard(
    bill: RecurringBill,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val completed = isBillCompleted(bill)
    val durationLabel = formatBillDurationSummary(bill)
    val showMonthlySchedule = bill.enabled && !completed &&
        bill.frequency == RecurringFrequency.MONTHLY &&
        bill.autoListMonthly
    val (upcomingDates, hiddenCount) = if (showMonthlySchedule) {
        buildUpcomingBillDates(bill, maxPreviewCount = 12)
    } else {
        emptyList<UpcomingBillOccurrence>() to 0
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${bill.title} [${bill.category}]",
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (completed) {
                            "${bill.frequency.label} • ₱${String.format(Locale.US, "%,.2f", bill.amount)}"
                        } else {
                            "${bill.frequency.label} • ₱${String.format(Locale.US, "%,.2f", bill.amount)} • Next: ${formatEpochDay(bill.nextDueEpochDay)}"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            completed -> GreenPositive
                            bill.durationMonths > 0 -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Bill")
                }
                Switch(
                    checked = bill.enabled && !completed,
                    enabled = !completed,
                    onCheckedChange = onToggle
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Bill", tint = RedExpense)
                }
            }

            if (upcomingDates.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(4.dp))
                val header = if (bill.durationMonths > 0) {
                    "Upcoming Monthly Bills (${upcomingDates.size + hiddenCount} remaining):"
                } else {
                    "Upcoming Monthly Bills (next ${upcomingDates.size}):"
                }
                Text(
                    text = header,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(2.dp))
                upcomingDates.forEach { occ ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (bill.durationMonths > 0) {
                                "#${occ.cycleNumber}/${bill.durationMonths}  ${formatEpochDay(occ.epochDay)}"
                            } else {
                                "• ${formatEpochDay(occ.epochDay)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = String.format(Locale.US, "₱%,.2f", bill.amount),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                if (hiddenCount > 0) {
                    Text(
                        text = "... +$hiddenCount more monthly ${if (hiddenCount == 1) "bill" else "bills"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
