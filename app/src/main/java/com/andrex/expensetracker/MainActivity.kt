package com.andrex.expensetracker

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.abs

private const val PREFS_NAME = "expense_tracker_prefs"
private const val KEY_ENTRIES = "entries_json"
private const val KEY_LEARNED_KEYWORDS = "learned_keywords_json"
private const val KEY_DARK_MODE = "is_dark_mode"
private const val KEY_DAILY_DEDUCT = "daily_deduct_amount"
private const val KEY_LAST_DEDUCT_DAY = "last_deduct_day"
private const val GITHUB_LATEST_RELEASE_API =
    "https://api.github.com/repos/drexk/Expenses-Tracker/releases/latest"

private val EXPENSE_CATEGORIES = listOf("Food", "Fare", "School", "Bills", "Wear", "Misc")

private data class LedgerItem(
    val id: Long,
    val title: String,
    val category: String,
    val amount: Double,
    val isIncome: Boolean,
    val timestamp: String,
    val dayKey: String
)

private data class DetectionResult(
    val category: String,
    val cleanTitle: String,
    val learnablePhrase: String,
    val needsConfirmation: Boolean
)

private data class PendingDeduction(
    val amount: Double,
    val initialTitle: String,
    val learnablePhrase: String,
    val suggestedCategory: String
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
                    onToggleDarkMode = { enabled: Boolean ->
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
    val learnedKeywords = remember {
        mutableStateMapOf<String, String>().apply {
            putAll(loadLearnedKeywords(prefs))
        }
    }

    var dailyDeductAmount by remember {
        mutableStateOf(prefs.getFloat(KEY_DAILY_DEDUCT, 0f).toDouble())
    }
    var showSettings by remember { mutableStateOf(false) }
    var showAddCashDialog by remember { mutableStateOf(false) }
    var pendingDeduction by remember { mutableStateOf<PendingDeduction?>(null) }
    var editingItem by remember { mutableStateOf<LedgerItem?>(null) }
    var deletingItem by remember { mutableStateOf<LedgerItem?>(null) }

    LaunchedEffect(Unit) {
        val lastDeductDay = prefs.getString(KEY_LAST_DEDUCT_DAY, "") ?: ""
        if (dailyDeductAmount > 0.0 && lastDeductDay != todayKey) {
            val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date())
            itemsList.add(
                0,
                LedgerItem(
                    id = System.nanoTime(),
                    title = "Daily Deduction",
                    category = "Bills",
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
    val todayItems = itemsList.filter { it.dayKey == todayKey }
    val todayIn = todayItems.filter { it.isIncome }.sumOf { it.amount }
    val todayOut = todayItems.filter { !it.isIncome }.sumOf { it.amount }
    val todayNet = todayIn - todayOut

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = textColor,
        unfocusedTextColor = textColor,
        cursorColor = accentColor,
        focusedBorderColor = accentColor,
        unfocusedBorderColor = textColor.copy(alpha = 0.55f),
        focusedLabelColor = accentColor,
        unfocusedLabelColor = textColor.copy(alpha = 0.75f)
    )

    fun commitEntry(title: String, category: String, amount: Double, isIncome: Boolean) {
        val now = Date()
        val dateStr = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(now)
        val currentDay = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        itemsList.add(
            0,
            LedgerItem(
                id = System.nanoTime(),
                title = title,
                category = category,
                amount = amount,
                isIncome = isIncome,
                timestamp = dateStr,
                dayKey = currentDay
            )
        )
        saveEntries(prefs, itemsList)
    }

    fun handleDeductClick() {
        val value = amountInput.toDoubleOrNull()
        if (value != null && value > 0.0) {
            val detection = detectCategoryAndName(titleInput, learnedKeywords)
            if (!detection.needsConfirmation) {
                commitEntry(
                    title = detection.cleanTitle,
                    category = detection.category,
                    amount = value,
                    isIncome = false
                )
                titleInput = ""
                amountInput = ""
            } else {
                pendingDeduction = PendingDeduction(
                    amount = value,
                    initialTitle = detection.cleanTitle,
                    learnablePhrase = detection.learnablePhrase,
                    suggestedCategory = detection.category
                )
            }
        }
    }

    Scaffold(containerColor = Color.Transparent) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { showAddCashDialog = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF16A34A),
                            contentColor = Color(0xFFFFFFFF)
                        )
                    ) {
                        Text(text = "+ Cash")
                    }
                    IconButton(
                        onClick = { showSettings = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = textColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            SummaryRingCard(
                isDarkMode = isDarkMode,
                textColor = textColor,
                totalBalance = totalBalance,
                todayIn = todayIn,
                todayOut = todayOut,
                todayNet = todayNet,
                dailyDeductAmount = dailyDeductAmount
            )

            OutlinedTextField(
                value = titleInput,
                onValueChange = { titleInput = it },
                label = { Text(text = "Product / Expense Name (auto-categorized)") },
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
                label = { Text(text = "Expense Amount (₱)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                colors = inputColors
            )

            Button(
                onClick = { handleDeductClick() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFDC2626),
                    contentColor = Color(0xFFFFFFFF)
                )
            ) {
                Text(text = "- Deduct Expense")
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
                                    text = "${entry.category} • ${entry.timestamp}",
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
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            TextButton(onClick = { editingItem = entry }) {
                                Text(text = "Edit", color = accentColor)
                            }
                            TextButton(onClick = { deletingItem = entry }) {
                                Text(text = "Del", color = Color(0xFFEF4444))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddCashDialog) {
        AddCashDialog(
            isDarkMode = isDarkMode,
            textColor = textColor,
            accentColor = accentColor,
            inputColors = inputColors,
            onConfirmAddCash = { sourceNote: String, cashAmount: Double ->
                commitEntry(
                    title = sourceNote.trim().ifEmpty { "Wallet Cash In" },
                    category = "Cash In",
                    amount = cashAmount,
                    isIncome = true
                )
                showAddCashDialog = false
            },
            onDismiss = { showAddCashDialog = false }
        )
    }

    if (pendingDeduction != null) {
        ConfirmDeductionDialog(
            pending = pendingDeduction!!,
            isDarkMode = isDarkMode,
            textColor = textColor,
            accentColor = accentColor,
            inputColors = inputColors,
            onConfirmAndLearn = { finalTitle: String, finalCategory: String, phraseToSave: String? ->
                val cleanTitle = finalTitle.trim().ifEmpty { "Unnamed Item" }
                commitEntry(
                    title = cleanTitle,
                    category = finalCategory,
                    amount = pendingDeduction!!.amount,
                    isIncome = false
                )
                if (!phraseToSave.isNullOrBlank()) {
                    learnedKeywords[phraseToSave.lowercase(Locale.US)] = finalCategory
                    saveLearnedKeywords(prefs, learnedKeywords)
                }
                titleInput = ""
                amountInput = ""
                pendingDeduction = null
            },
            onDismiss = { pendingDeduction = null }
        )
    }

    if (editingItem != null) {
        EditEntryDialog(
            item = editingItem!!,
            isDarkMode = isDarkMode,
            textColor = textColor,
            accentColor = accentColor,
            inputColors = inputColors,
            onSave = { updatedTitle: String, updatedCategory: String ->
                val idx = itemsList.indexOfFirst { it.id == editingItem!!.id }
                if (idx >= 0) {
                    itemsList[idx] = itemsList[idx].copy(
                        title = updatedTitle.trim().ifEmpty { itemsList[idx].title },
                        category = updatedCategory
                    )
                    saveEntries(prefs, itemsList)
                }
                editingItem = null
            },
            onDismiss = { editingItem = null }
        )
    }

    if (deletingItem != null) {
        ConfirmDeleteDialog(
            item = deletingItem!!,
            isDarkMode = isDarkMode,
            textColor = textColor,
            accentColor = accentColor,
            onConfirmDelete = { target: LedgerItem ->
                itemsList.removeAll { it.id == target.id }
                saveEntries(prefs, itemsList)
                deletingItem = null
            },
            onDismiss = { deletingItem = null }
        )
    }

    if (showSettings) {
        SettingsDialog(
            isDarkMode = isDarkMode,
            onToggleDarkMode = onToggleDarkMode,
            currentDailyDeduct = dailyDeductAmount,
            onSaveDailyDeduct = { newDaily: Double ->
                dailyDeductAmount = newDaily
                prefs.edit().putFloat(KEY_DAILY_DEDUCT, newDaily.toFloat()).apply()
            },
            appVersion = appVersion,
            textColor = textColor,
            accentColor = accentColor,
            inputColors = inputColors,
            onExportLogs = {
                val report = buildExportSummary(itemsList, totalBalance)
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Expense Tracker Logs ($todayKey)")
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Export Expense Logs"))
            },
            onCheckUpdate = { onResult: (Result<UpdateInfo>) -> Unit ->
                coroutineScope.launch {
                    val result = fetchLatestGithubRelease(appVersion)
                    onResult(result)
                }
            },
            onOpenDownloadUrl = { url: String ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                context.startActivity(intent)
            },
            onConfirmReset = {
                itemsList.clear()
                learnedKeywords.clear()
                dailyDeductAmount = 0.0
                prefs.edit()
                    .remove(KEY_ENTRIES)
                    .remove(KEY_LEARNED_KEYWORDS)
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
private fun SummaryRingCard(
    isDarkMode: Boolean,
    textColor: Color,
    totalBalance: Double,
    todayIn: Double,
    todayOut: Double,
    todayNet: Double,
    dailyDeductAmount: Double
) {
    val ringPercent = if (todayIn > 0.0) {
        ((todayOut / todayIn) * 100.0).coerceIn(0.0, 100.0)
    } else if (todayOut > 0.0) {
        100.0
    } else {
        0.0
    }
    val sweepAngle = (ringPercent / 100.0 * 360.0).toFloat()
    val trackColor = if (isDarkMode) Color(0xFF334155) else Color(0xFFE2E8F0)
    val arcColor = if (ringPercent >= 80.0) Color(0xFFEF4444) else Color(0xFF22C55E)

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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = String.format(Locale.US, "Wallet Balance: ₱%.2f", totalBalance),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (totalBalance >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "Today In: +₱%.2f", todayIn),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF22C55E)
                    )
                    Text(
                        text = String.format(Locale.US, "Today Out: -₱%.2f", todayOut),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFEF4444)
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Net: %s₱%.2f",
                            if (todayNet >= 0.0) "+" else "-",
                            abs(todayNet)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (todayNet >= 0.0) Color(0xFF22C55E) else Color(0xFFEF4444)
                    )
                }

                Box(
                    modifier = Modifier.size(84.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = stroke
                        )
                        if (sweepAngle > 0f) {
                            drawArc(
                                color = arcColor,
                                startAngle = -90f,
                                sweepAngle = sweepAngle,
                                useCenter = false,
                                style = stroke
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = String.format(Locale.US, "%.0f%%", ringPercent),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = textColor
                        )
                        Text(
                            text = "Spent",
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            if (dailyDeductAmount > 0.0) {
                Text(
                    text = String.format(Locale.US, "Auto-Deduct: -₱%.2f/day", dailyDeductAmount),
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor.copy(alpha = 0.72f)
                )
            }
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(
    item: LedgerItem,
    isDarkMode: Boolean,
    textColor: Color,
    accentColor: Color,
    onConfirmDelete: (LedgerItem) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogContainer = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogContainer,
        title = {
            Text(text = "Delete Entry?", fontWeight = FontWeight.Bold, color = textColor)
        },
        text = {
            Text(
                text = String.format(
                    Locale.US,
                    "Remove \"%s\" (%s₱%.2f) from your history?",
                    item.title,
                    if (item.isIncome) "+" else "-",
                    item.amount
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = textColor.copy(alpha = 0.85f)
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirmDelete(item) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFDC2626),
                    contentColor = Color(0xFFFFFFFF)
                )
            ) {
                Text(text = "Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel", color = accentColor)
            }
        }
    )
}

@Composable
private fun AddCashDialog(
    isDarkMode: Boolean,
    textColor: Color,
    accentColor: Color,
    inputColors: TextFieldColors,
    onConfirmAddCash: (String, Double) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogContainer = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
    var sourceInput by remember { mutableStateOf("") }
    var cashInput by remember { mutableStateOf("") }
    val parsed = cashInput.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogContainer,
        title = {
            Text(text = "Add Wallet Cash", fontWeight = FontWeight.Bold, color = textColor)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Only add cash that is physically in your wallet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor.copy(alpha = 0.8f)
                )
                OutlinedTextField(
                    value = sourceInput,
                    onValueChange = { sourceInput = it },
                    label = { Text(text = "Source (e.g., Allowance, Salary)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = inputColors
                )
                OutlinedTextField(
                    value = cashInput,
                    onValueChange = { raw ->
                        if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                            cashInput = raw
                        }
                    },
                    label = { Text(text = "Cash Amount (₱)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    colors = inputColors
                )
            }
        },
        confirmButton = {
            Button(
                enabled = parsed > 0.0,
                onClick = { onConfirmAddCash(sourceInput, parsed) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF16A34A),
                    contentColor = Color(0xFFFFFFFF)
                )
            ) {
                Text(text = "Confirm Cash In")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel", color = accentColor)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmDeductionDialog(
    pending: PendingDeduction,
    isDarkMode: Boolean,
    textColor: Color,
    accentColor: Color,
    inputColors: TextFieldColors,
    onConfirmAndLearn: (String, String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogContainer = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
    var productName by remember { mutableStateOf(pending.initialTitle) }
    var selectedCategory by remember { mutableStateOf(pending.suggestedCategory) }
    var awaitingFinalCheck by remember { mutableStateOf(false) }

    val phraseCandidate = pending.learnablePhrase.ifBlank {
        productName.trim().lowercase(Locale.US)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogContainer,
        title = {
            Text(
                text = if (awaitingFinalCheck) "Confirm Category Assignment" else "New Item Category",
                fontWeight = FontWeight.Bold,
                color = textColor
            )
        },
        text = {
            if (!awaitingFinalCheck) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "\"%s\" (₱%.2f) isn't in a known category yet. Choose its category:",
                            productName.ifBlank { "Item" },
                            pending.amount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.85f)
                    )
                    OutlinedTextField(
                        value = productName,
                        onValueChange = { productName = it },
                        label = { Text(text = "Product Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = inputColors
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EXPENSE_CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(text = cat) }
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Are you sure \"${productName.trim()}\" is really in \"$selectedCategory\"?",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor
                    )
                    Text(
                        text = "Saving this will remember \"${phraseCandidate}\" under $selectedCategory for future deductions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.8f)
                    )
                }
            }
        },
        confirmButton = {
            if (!awaitingFinalCheck) {
                Button(
                    enabled = productName.trim().isNotEmpty(),
                    onClick = { awaitingFinalCheck = true }
                ) {
                    Text(text = "Next")
                }
            } else {
                Button(
                    onClick = {
                        onConfirmAndLearn(
                            productName,
                            selectedCategory,
                            phraseCandidate.ifBlank { null }
                        )
                    }
                ) {
                    Text(text = "Yes, Save")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (awaitingFinalCheck) {
                        awaitingFinalCheck = false
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text(text = if (awaitingFinalCheck) "Back" else "Cancel", color = accentColor)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditEntryDialog(
    item: LedgerItem,
    isDarkMode: Boolean,
    textColor: Color,
    accentColor: Color,
    inputColors: TextFieldColors,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogContainer = if (isDarkMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
    var nameInput by remember { mutableStateOf(item.title) }
    var categoryInput by remember { mutableStateOf(item.category) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogContainer,
        title = {
            Text(text = "Fix Entry Name / Category", fontWeight = FontWeight.Bold, color = textColor)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(text = "Product / Note Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = inputColors
                )
                if (!item.isIncome) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EXPENSE_CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = categoryInput == cat,
                                onClick = { categoryInput = cat },
                                label = { Text(text = cat) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(nameInput, categoryInput) }) {
                Text(text = "Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel", color = accentColor)
            }
        }
    )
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
    inputColors: TextFieldColors,
    onExportLogs: () -> Unit,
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
            Text(text = "Settings & App Info", fontWeight = FontWeight.Bold, color = textColor)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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

                Text(text = "Daily Auto-Deduction (₱)", fontWeight = FontWeight.SemiBold, color = textColor)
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
                        label = { Text(text = "0.00 = Off") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        colors = inputColors
                    )
                    Button(onClick = { onSaveDailyDeduct(dailyInput.toDoubleOrNull() ?: 0.0) }) {
                        Text(text = "Save")
                    }
                }

                HorizontalDivider(color = textColor.copy(alpha = 0.15f))

                OutlinedButton(
                    onClick = onExportLogs,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Export / Share Logs", color = textColor)
                }

                HorizontalDivider(color = textColor.copy(alpha = 0.15f))

                Text(text = "Installed Version: v$appVersion", fontWeight = FontWeight.SemiBold, color = textColor)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !isCheckingUpdate,
                        onClick = {
                            isCheckingUpdate = true
                            updateStatus = "Checking GitHub Releases..."
                            availableUpdateUrl = null
                            onCheckUpdate { res: Result<UpdateInfo> ->
                                isCheckingUpdate = false
                                res.onSuccess { info: UpdateInfo ->
                                    if (info.isNewer) {
                                        updateStatus = "New version available: ${info.tagName}"
                                        availableUpdateUrl = info.downloadUrl
                                    } else {
                                        updateStatus = "You are up to date (${info.tagName})."
                                    }
                                }.onFailure { err: Throwable ->
                                    updateStatus = "Check failed: ${err.message ?: "Network error"}"
                                }
                            }
                        }
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(text = "Check for Updates", color = textColor)
                    }
                    if (availableUpdateUrl != null) {
                        Button(onClick = { onOpenDownloadUrl(availableUpdateUrl!!) }) {
                            Text(text = "Download")
                        }
                    }
                }
                if (updateStatus != null) {
                    Text(
                        text = updateStatus!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.85f)
                    )
                }

                HorizontalDivider(color = textColor.copy(alpha = 0.15f))

                Text(
                    text = "Reset All Data (type DELETE to unlock)",
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFEF4444)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it },
                        label = { Text(text = "Type DELETE") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = inputColors
                    )
                    Button(
                        enabled = deleteConfirmText == "DELETE",
                        onClick = onConfirmReset,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color(0xFFFFFFFF)
                        )
                    ) {
                        Text(text = "Reset")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Close", color = accentColor)
            }
        }
    )
}

private fun detectCategoryAndName(
    rawInput: String,
    learnedKeywords: Map<String, String>
): DetectionResult {
    val clean = rawInput.trim()
    if (clean.isEmpty()) {
        return DetectionResult(
            category = "Misc",
            cleanTitle = "",
            learnablePhrase = "",
            needsConfirmation = true
        )
    }

    val lower = clean.lowercase(Locale.US)
    val formattedTitle = clean.replaceFirstChar {
        if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
    }

    learnedKeywords.entries.firstOrNull { (phrase, _) ->
        phrase.isNotBlank() && lower.contains(phrase)
    }?.let { (phrase, learnedCategory) ->
        return DetectionResult(
            category = learnedCategory,
            cleanTitle = formattedTitle,
            learnablePhrase = phrase,
            needsConfirmation = false
        )
    }

    val foodWords = listOf(
        "food", "lunch", "dinner", "breakfast", "snack", "coffee", "rice",
        "meal", "drink", "milk tea", "bread", "burger", "noodles", "viand", "ulam"
    )
    val fareWords = listOf(
        "fare", "jeep", "jeepney", "bus", "trike", "tricycle", "grab", "taxi",
        "gas", "fuel", "petrol", "toll", "ride", "commute", "pamasahe"
    )
    val schoolWords = listOf(
        "school", "tuition", "book", "notebook", "pen", "pencil", "paper",
        "print", "printing", "project", "uniform", "lab", "exam", "bond paper"
    )
    val billsWords = listOf(
        "bill", "electric", "electricity", "water bill", "wifi", "internet",
        "load", "data", "rent", "power", "utility", "subscription"
    )
    val wearWords = listOf(
        "wear", "shirt", "t-shirt", "tshirt", "pants", "jeans", "shorts",
        "jacket", "hoodie", "shoe", "shoes", "sneakers", "sandals", "slippers",
        "cap", "hat", "socks", "belt", "dress", "skirt"
    )

    val matchedCategories = mutableListOf<String>()
    if (foodWords.any { lower.contains(it) }) matchedCategories.add("Food")
    if (fareWords.any { lower.contains(it) }) matchedCategories.add("Fare")
    if (schoolWords.any { lower.contains(it) }) matchedCategories.add("School")
    if (billsWords.any { lower.contains(it) }) matchedCategories.add("Bills")
    if (wearWords.any { lower.contains(it) }) matchedCategories.add("Wear")

    return when {
        matchedCategories.size == 1 -> DetectionResult(
            category = matchedCategories.first(),
            cleanTitle = formattedTitle,
            learnablePhrase = lower,
            needsConfirmation = false
        )
        matchedCategories.size > 1 -> DetectionResult(
            category = matchedCategories.first(),
            cleanTitle = formattedTitle,
            learnablePhrase = lower,
            needsConfirmation = true
        )
        else -> DetectionResult(
            category = "Misc",
            cleanTitle = formattedTitle,
            learnablePhrase = lower,
            needsConfirmation = true
        )
    }
}

private fun saveLearnedKeywords(prefs: SharedPreferences, map: Map<String, String>) {
    val obj = JSONObject()
    for ((k, v) in map) {
        obj.put(k, v)
    }
    prefs.edit().putString(KEY_LEARNED_KEYWORDS, obj.toString()).apply()
}

private fun loadLearnedKeywords(prefs: SharedPreferences): Map<String, String> {
    val raw = prefs.getString(KEY_LEARNED_KEYWORDS, null) ?: return emptyMap()
    return try {
        val obj = JSONObject(raw)
        val result = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optString(key, "")
            if (key.isNotBlank() && value.isNotBlank()) {
                result[key] = value
            }
        }
        result
    } catch (_: Exception) {
        emptyMap()
    }
}

private fun buildExportSummary(list: List<LedgerItem>, balance: Double): String {
    val sb = StringBuilder()
    sb.appendLine(String.format(Locale.US, "Wallet Balance: ₱%.2f", balance))
    sb.appendLine("----------------------------------------")
    for (item in list) {
        val sign = if (item.isIncome) "+" else "-"
        sb.appendLine(
            String.format(
                Locale.US,
                "%s | %s (%s) | %s₱%.2f",
                item.timestamp,
                item.title,
                item.category,
                sign,
                item.amount
            )
        )
    }
    return sb.toString()
}

private fun saveEntries(prefs: SharedPreferences, list: List<LedgerItem>) {
    val array = JSONArray()
    for (item in list) {
        val obj = JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("category", item.category)
            put("amount", item.amount)
            put("isIncome", item.isIncome)
            put("timestamp", item.timestamp)
            put("dayKey", item.dayKey)
        }
        array.put(obj)
    }
    prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
}

private fun loadEntries(prefs: SharedPreferences): List<LedgerItem> {
    val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
    return try {
        val array = JSONArray(raw)
        val result = mutableListOf<LedgerItem>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            result.add(
                LedgerItem(
                    id = obj.optLong("id", System.nanoTime() + i),
                    title = obj.optString("title", "Entry"),
                    category = obj.optString(
                        "category",
                        if (obj.optBoolean("isIncome", false)) "Cash In" else "Misc"
                    ),
                    amount = obj.optDouble("amount", 0.0),
                    isIncome = obj.optBoolean("isIncome", false),
                    timestamp = obj.optString("timestamp", ""),
                    dayKey = obj.optString("dayKey", "")
                )
            )
        }
        result
    } catch (_: Exception) {
        emptyList()
    }
}

private fun getInstalledAppVersion(context: Context): String {
    return try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName ?: "1.0"
    } catch (_: Exception) {
        "1.0"
    }
}

private suspend fun fetchLatestGithubRelease(currentVersion: String): Result<UpdateInfo> =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(GITHUB_LATEST_RELEASE_API)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ExpenseTracker-Android")
                connectTimeout = 10000
                readTimeout = 10000
            }
            val code = conn.responseCode
            if (code != 200) {
                return@withContext Result.failure(Exception("HTTP $code"))
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "")
            val htmlUrl = json.optString(
                "html_url",
                "https://github.com/drexk/Expenses-Tracker/releases"
            )
            var apkUrl = htmlUrl
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val download = asset.optString("browser_download_url", "")
                    if (download.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = download
                        break
                    }
                }
            }
            val cleanRemote = tagName.removePrefix("v").trim()
            val cleanLocal = currentVersion.removePrefix("v").trim()
            val isNewer = cleanRemote.isNotEmpty() && cleanRemote != cleanLocal
            Result.success(
                UpdateInfo(
                    tagName = tagName.ifEmpty { "latest" },
                    downloadUrl = apkUrl,
                    isNewer = isNewer
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
