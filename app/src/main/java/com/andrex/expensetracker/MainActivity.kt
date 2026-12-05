package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS_NAME = "expense_tracker_prefs"
private const val KEY_ENTRIES = "entries_json"
private const val KEY_DARK_MODE = "is_dark_mode"
private const val KEY_DAILY_DEDUCT = "daily_deduct_amount"
private const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
private const val GITHUB_LATEST_RELEASE_API =
    "https://api.github.com/repos/drexk/Expenses-Tracker/releases/latest"

private data class LedgerItem(
    val id: Long,
    val title: String,
    val amount: Double,
    val isIncome: Boolean,
    val timestamp: String,
    val dayKey: String
)

private data class UpdateInfo(
    val tagName: String,
    val downloadUrl: String,
    val isNewer: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedDarkMode = prefs.getBoolean(KEY_DARK_MODE, true)

        setContent {
            var isDarkMode by remember { mutableStateOf(savedDarkMode) }

            val backgroundColor = if (isDarkMode) Color(0xFF121212) else Color(0xFFF8FAFC)
            val textColor = if (isDarkMode) Color(0xFFFFFFFF) else Color(0xFF111827)
            val accentColor = if (isDarkMode) Color(0xFF60A5FA) else Color(0xFF2563EB)

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = backgroundColor
            ) {
                ExpenseTrackerApp(
                    isDarkMode = isDarkMode,
                    onToggleDarkMode = { enabled ->
                        isDarkMode = enabled
                        prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
                    },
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
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val coroutineScope = rememberCoroutineScope()

    val appVersion = remember { getInstalledAppVersion(context) }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var titleInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    val itemsList = remember {
        mutableStateListOf<LedgerItem>().apply {
            addAll(loadEntries(prefs))
        }
    }

    var dailyDeductAmount by remember {
        mutableStateOf(prefs.getFloat(KEY_DAILY_DEDUCT, 0f).toDouble())
    }
    var showSettings by remember { mutableStateOf(false) }

    // Apply daily recurring deduction once per calendar day if configured
    LaunchedEffect(Unit) {
        val lastDeductDay = prefs.getString(KEY_LAST_DEDUCT_DAY, "") ?: ""
        if (dailyDeductAmount > 0.0 && lastDeductDay != todayKey) {
            val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date())
            itemsList.add(
                0,
                LedgerItem(
                    id = System.nanoTime(),
                    title = "Daily Deduction",
                    amount = dailyDeductAmount,
                    isIncome = false,
                    timestamp = stamp,
                    dayKey = todayKey
                )
            )
            saveEntries(prefs, itemsList)
            prefs.edit().putString(KEY_LAST_DEDUCT_DAY, todayKey).apply()
        }
    }

    val totalBalance = itemsList.sumOf { if (it.isIncome) it.amount else -it.amount }
    val todayNet = itemsList
        .filter { it.dayKey == todayKey }
        .sumOf { if (it.isIncome) it.amount else -it.amount }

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
            val now = Date()
            val dateStr = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(now)
            val currentDay = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
            itemsList.add(
                0,
                LedgerItem(
                    id = System.nanoTime(),
                    title = titleInput.trim().ifEmpty { if (isIncome) "Cash In" else "Expense" },
                    amount = value,
                    isIncome = isIncome,
                    timestamp = dateStr,
                    dayKey = currentDay
                )
            )
            saveEntries(prefs, itemsList)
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
                Column {
                    Text(
                        text = "Expense Tracker",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                    Text(
                        text = "v$appVersion",
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.65f)
                    )
                }
                OutlinedButton(onClick = { showSettings = true }) {
                    Text(text = "Settings", color = textColor)
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "Balance: ₱%.2f", totalBalance),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (totalBalance >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Today: %s₱%.2f",
                                if (todayNet >= 0.0) "+" else "-",
                                kotlin.math.abs(todayNet)
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (todayNet >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
                        )
                        if (dailyDeductAmount > 0.0) {
                            Text(
                                text = String.format(Locale.US, "Daily: -₱%.2f/day", dailyDeductAmount),
                                style = MaterialTheme.typography.bodySmall,
                                color = textColor.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
            }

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

            Spacer(modifier = Modifier.height(2.dp))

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
                            TextButton(
                                onClick = {
                                    itemsList.remove(entry)
                                    saveEntries(prefs, itemsList)
                                }
                            ) {
                                Text(text = "Del", color = textColor.copy(alpha = 0.7f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            isDarkMode = isDarkMode,
            onToggleDarkMode = onToggleDarkMode,
            currentDailyDeduct = dailyDeductAmount,
            onSaveDailyDeduct = { newDaily ->
                dailyDeductAmount = newDaily
                prefs.edit().putFloat(KEY_DAILY_DEDUCT, newDaily.toFloat()).apply()
            },
            appVersion = appVersion,
            textColor = textColor,
            accentColor = accentColor,
            inputColors = inputColors,
            onCheckUpdate = { onResult ->
                coroutineScope.launch {
                    val result = fetchLatestGithubRelease(appVersion)
                    onResult(result)
                }
            },
            onOpenDownloadUrl = { url ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                context.startActivity(intent)
            },
            onConfirmReset = {
                itemsList.clear()
                dailyDeductAmount = 0.0
                prefs.edit()
                    .remove(KEY_ENTRIES)
                    .remove(KEY_DAILY_DEDUCT)
                    .remove(KEY_LAST_DEDUCT_DAY)
                    .apply()
                showSettings = false
            },
            onDismiss = { showSettings = false }
        )
    }
}

@Composable
private fun SettingsDialog(
    isDarkMode: Boolean,
    onToggleDarkMode: (Boolean) -> Unit,
    currentDailyDeduct: Double,
    onSaveDailyDeduct: (Double) -> Unit,
    appVersion: String,
    textColor: Color,
    accentColor: Color,
    inputColors: androidx.compose.material3.TextFieldColors,
    onCheckUpdate: ((Result<UpdateInfo>) -> Unit) -> Unit,
    onOpenDownloadUrl: (String) -> Unit,
    onConfirmReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val dialogContainer = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)

    var dailyInput by remember {
        mutableStateOf(
            if (currentDailyDeduct > 0.0) String.format(Locale.US, "%.2f", currentDailyDeduct) else ""
        )
    }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var availableUpdateUrl by remember { mutableStateOf<String?>(null) }
    var deleteConfirmText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogContainer,
        title = {
            Text(
                text = "Settings & App Info",
                fontWeight = FontWeight.Bold,
                color = textColor
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isDarkMode) "Theme: Dark Mode" else "Theme: Light Mode",
                        color = textColor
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

                HorizontalDivider(color = textColor.copy(alpha = 0.15f))

                Text(
                    text = "Daily Auto-Deduction (₱)",
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = dailyInput,
                        onValueChange = { raw ->
                            if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                dailyInput = raw
                            }
                        },
                        label = { Tex
