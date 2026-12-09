package com.andrex.expensetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun CustomRulesDialog(
    rules: Map<String, String>,
    onDeleteRule: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sorted = rules.entries.sortedBy { it.key }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved Auto-Category Rules") },
        text = {
            if (sorted.isEmpty()) {
                Text(
                    "No saved keyword rules yet. Check \"Remember for next time\" when picking a category to create one.",
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                Column(
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sorted.forEach { (keyword, category) ->
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(keyword, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(category, style = MaterialTheme.typography.bodySmall, color = categoryColor(category))
                                }
                                IconButton(onClick = { onDeleteRule(keyword) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove Rule", tint = RedExpense)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
