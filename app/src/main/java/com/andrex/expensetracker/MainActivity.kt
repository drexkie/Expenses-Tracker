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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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

data class ExpenseEntry(
    val id: Long,
    val label: String,
    val amount: Double,
    val isIncome: Boolean,
    val timestamp: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var isDarkMode by remember { mutableStateOf(true) }
            val surfaceColor = if (isDarkMode) Color(0xFF121212) else Color(0xFFF8FAFC)
            val textColor = if (isDarkMode) Color(0xFFF5F7FA) else Color(0xFF111827)
            val accentColor = if (isDarkMode) Color(0xFF60A5FA) else Color(0xFF2563EB)

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = surfaceColor
            ) {
                ExpenseTrackerScreen(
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
fun ExpenseTrackerScreen(
    isDarkMode: Boolean,
    onToggleDarkMode: (Boolean) -> Unit,
    textColor: Color,
    accentColor: Color
) {
    var noteText by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    val entries = remember { mutableStateListOf<ExpenseEntry>() }

    val balance = entries.sumOf { entry -> if (entry.isIncome) entry.amount else -entry.amount }

    Scaffold(
        containerColor = Color.Transparent
    ) { innerPadding ->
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
                        onCheckedChange = onToggleDarkMode
                    )
                }
            }

            Text(
                text = String.format(Locale.US, "Balance: ₱%.2f", balance),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (balance >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
            )

            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text(text = "Description", color = textColor.copy(alpha = 0.75f)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textColor,
                    unfocusedTextColor = textColor,
                    cursorColor = accentColor,
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = textColor.copy(alpha = 0.4f)
                )
            )

            OutlinedTextField(
                value = amountText,
                onValueChange = { input ->
                    if (input.isEmpty() || input.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                        amountText = input
                    }
                },
                label = { Text(text = "Amount (₱)", color = textColor.copy(alpha = 0.75f)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textColor,
                    unfocusedTextColor = textColor,
                    cursorColor = accentColor,
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = textColor.copy(alpha = 0.4f)
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val parsed = amountText.toDoubleOrNull()
                        if (parsed != null && parsed > 0.0) {
                            val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date())
                            entries.add(
                                0,
                                ExpenseEntry(
                                    id = System.currentTimeMillis(),
                                    label = noteText.ifBlank { "Cash In" },
                                    amount = parsed,
                                    isIncome = true,
                                    timestamp = stamp
                                )
                            )
                            noteText = ""
                            amountText = ""
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = "+ Add")
                }

                Button(
                    onClick = {
                        val parsed = amountText.toDoubleOrNull()
                        if (parsed != null && parsed > 0.0) {
                            val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date())
                            entries.add(
                                0,
                                ExpenseEntry(
                                    id = System.currentTimeMillis(),
                                    label = noteText.ifBlank { "Expense" },
                                    amount = parsed,
                                    isIncome = false,
                                    timestamp = stamp
                                )
                            )
                            noteText = ""
                            amountText = ""
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = "- Deduct")
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(entries, key = { it.id }) { item ->
                    val entryIsIncome = item.isIncome
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = item.label,
                                    fontWeight = FontWeight.Medium,
                                    color = textColor
                                )
                                Text(
                                    text = item.timestamp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textColor.copy(alpha = 0.7f)
                                )
                            }
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%s₱%.2f",
                                    if (entryIsIncome) "+" else "-",
                                    item.amount
                                ),
                                fontWeight = FontWeight.Bold,
                                color = if (entryIsIncome) Color(0xFF22C55E) else Color(0xFFEF4444)
                            )
                        }
                    }
                }
            }
        }
    }
}
