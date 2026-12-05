package com.andrex.expensetracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LedgerItem(
    val id: Long,
    val title: String,
    val amount: Double,
    val isIncome: Boolean,
    val timestamp: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var isDarkMode by remember { mutableStateOf(true) }

            val backgroundColor = if (isDarkMode) Color(0xFF121212) else Color(0xFFF8FAFC)
            val textColor = if (isDarkMode) Color(0xFFFFFFFF) else Color(0xFF111827)
            val accentColor = if (isDarkMode) Color(0xFF60A5FA) else Color(0xFF2563EB)

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = backgroundColor
            ) {
                ExpenseTrackerApp(
                    isDarkMode = isDarkMode,
                    onToggleDarkMode = { isDarkMode = it },
                    textColor = textColor,
                    accentColor = accentColor
                )
            }
        }
    }
}

@Composable
private fun ExpenseTrackerApp(
    isDarkMode: Boolean,
    onToggleDarkMode: (Boolean) -> Unit,
    textColor: Color,
    accentColor: Color
) {
    var titleInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    val itemsList = remember { mutableStateListOf<LedgerItem>() }

    val totalBalance = itemsList.sumOf { if (it.isIncome) it.amount else -it.amount }

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = textColor,
        unfocusedTextColor = textColor,
        cursorColor = accentColor,
        focusedBorderColor = accentColor,
        unfocusedBorderColor = textColor.copy(alpha = 0.55f),
        focusedLabelColor = accentColor,
        unfocusedLabelColor = textColor.copy(alpha = 0.75f)
    )

    fun addRecord(isIncome: Boolean) {
        val value = amountInput.toDoubleOrNull()
        if (value != null && value > 0.0) {
            val dateStr = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date())
            itemsList.add(
                0,
                LedgerItem(
                    id = System.nanoTime(),
                    title = titleInput.trim().ifEmpty { if (isIncome) "Cash In" else "Expense" },
                    amount = value,
                    isIncome = isIncome,
                    timestamp = dateStr
                )
            )
            titleInput = ""
            amountInput = ""
        }
    }

    Scaffold(containerColor = Color.Transparent) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Expense Tracker",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isDarkMode) "Dark" else "Light",
                        color = textColor,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = onToggleDarkMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFFFFFFFF),
                            checkedTrackColor = accentColor
                        )
                    )
                }
            }

            Text(
                text = String.format(Locale.US, "Balance: ₱%.2f", totalBalance),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (totalBalance >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
            )

            OutlinedTextField(
                value = titleInput,
                onValueChange = { titleInput = it },
                label = { Text(text = "Item / Note") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = inputColors
            )

            OutlinedTextField(
                value = amountInput,
                onValueChange = { raw ->
                    if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                        amountInput = raw
                    }
                },
                label = { Text(text = "Amount (₱)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = inputColors
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { addRecord(isIncome = true) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color(0xFFFFFFFF)
                    )
                ) {
                    Text(text = "+ Add")
                }

                Button(
                    onClick = { addRecord(isIncome = false) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color(0xFFFFFFFF)
                    )
                ) {
                    Text(text = "- Deduct")
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(itemsList, key = { it.id }) { entry ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    fontWeight = FontWeight.SemiBold,
                                    color = textColor
                                )
                                Text(
                                    text = entry.timestamp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textColor.copy(alpha = 0.72f)
                                )
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%s₱%.2f",
                                    if (entry.isIncome) "+" else "-",
                                    entry.amount
                                ),
                                fontWeight = FontWeight.Bold,
                                color = if (entry.isIncome) Color(0xFF22C55E) else Color(0xFFEF4444),
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            TextButton(onClick = { itemsList.remove(entry) }) {
                                Text(text = "Del", color = textColor.copy(alpha = 0.7f))
                            }
                        }
                    }
                }
            }
        }
    }
}
