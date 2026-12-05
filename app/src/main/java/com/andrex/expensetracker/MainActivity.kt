package com.andrex.expensetracker

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(
                Manifest.permission.POST_NOTIFICATIONS
            )
        }

        DailyReviewWorker.schedule10PMReview(this)

        setContent {
            ExpenseTrackerApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseTrackerApp() {
    val context = LocalContext.current
    val storage = remember { StorageManager(context) }
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf(storage.getEntries()) }
    var isDark by remember { mutableStateOf(storage.isDarkMode()) }
    var lastSync by remember { mutableStateOf(storage.getLastSyncTime()) }

    val bgColor = if (isDark) Color(0xFF14171A) else Color(0xFFF7F7F5)
    val cardColor = if (isDark) Color(0xFF1E2328) else Color(0xFFFFFFFF)
    val textColor = if (isDark) Color(0xFFE6E8EA) else Color(0xFF1E2022)
    val subTextColor = if (isDark) Color(0xFF9AA1A9) else Color(0xFF687076)
    val greenGlow = Color(0xFF2ECC71)
    val redGlow = Color(0xFFE74C3C)

    var flashColor by remember { mutableStateOf<Color?>(null) }

    var itemInput by remember { mutableStateOf("") }
    var priceInput by remember { mutableStateOf("") }
    var addMoneyInput by remember { mutableStateOf("") }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }

    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var updateStatusMsg by remember { mutableStateOf("") }

    LaunchedEffect(flashColor) {
        if (flashColor != null) {
            delay(900)
            flashColor = null
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    ModalDrawerSheet(
                        drawerContainerColor = cardColor,
                        modifier = Modifier.width(300.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = textColor)
                            HorizontalDivider(color = subTextColor.copy(alpha = 0.2f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (isDark) "Dark Mode" else "White Mode", color = textColor)
                                Switch(
                                    checked = isDark,
                                    onCheckedChange = {
                                        isDark = it
                                        storage.setDarkMode(it)
                                    }
                                )
                            }

                            Column {
                                Button(
                                    onClick = {
                                        val now = SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()).format(Date())
                                        storage.saveEntries(entries)
                                        storage.updateSyncTime(now)
                                        lastSync = now
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Sync Data Now")
                                }
                                Text("Last synced: $lastSync", fontSize = 12.sp, color = subTextColor)
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            updateStatusMsg = "Checking GitHub..."
                                            val rel = UpdateManager.checkForUpdate(BuildConfig.VERSION_NAME)
                                            if (rel != null) {
                                                availableRelease = rel
                                                updateStatusMsg = ""
                                            } else {
                                                updateStatusMsg = "You are on the latest version."
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Check for App Update")
                                }

                                if (updateStatusMsg.isNotEmpty()) {
                                    Text(updateStatusMsg, fontSize = 12.sp, color = subTextColor)
                                }

                                if (isDownloading) {
                                    LinearProgressIndicator(
                                        progress = { downloadProgress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        "Downloading update: ${(downloadProgress * 100).toInt()}%",
                                        fontSize = 12.sp,
                                        color = textColor
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    deleteConfirmText = ""
                                    showDeleteDialog = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = redGlow),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Delete All Logs", color = Color.White)
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            Text(
                                "Version ${BuildConfig.VERSION_NAME}",
                                fontSize = 13.sp,
                                color = subTextColor,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        }
                    }
                }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val handMoney = storage.getHandMoney(entries)
                val todayNet = storage.getTodayNet(entries)
                val weekNet = storage.getWeekNet(entries)
                val monthNet = storage.getMonthNet(entries)

                Scaffold(
                    containerColor = bgColor,
                    topBar = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Expense Tracker", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = textColor)
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = textColor)
                            }
                        }
                    }
                ) { padding ->
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            val borderModifier = if (flashColor != null) {
                                Modifier.border(3.dp, flashColor!!, RoundedCornerShape(16.dp))
                            } else Modifier

                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardColor),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().then(borderModifier)
                            ) {
                                Column(modifier = Modifier.padding(20.dp)) {
                                    Text("Overall Hand Money", fontSize = 14.sp, color = subTextColor)
                                    Text(
                                        text = "₱%.2f".format(handMoney),
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            flashColor != null -> flashColor!!
                                            handMoney < 0 -> redGlow
                                            else -> textColor
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        PeriodStat("Today", todayNet, subTextColor, greenGlow, redGlow)
                                        PeriodStat("This Week", weekNet, subTextColor, greenGlow, redGlow)
                                        PeriodStat("This Month", monthNet, subTextColor, greenGlow, redGlow)
                                    }
                                }
                            }
                        }

                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardColor),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = addMoneyInput,
                                        onValueChange = { addMoneyInput = it },
                                        label = { Text("Add Cash (₱)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f),
                                        singleLine = true
                                    )
                                    Button(
                                        onClick = {
                                            val amt = addMoneyInput.toDoubleOrNull()
                                            if (amt != null && amt > 0) {
                                                storage.addEntry(
                                                    ExpenseEntry(
                                                        title = "Added Money",
                                                        amount = amt,
                                                        type = TransactionType.ADD
                                                    )
                                                )
                                                entries = storage.getEntries()
                                                addMoneyInput = ""
                                                flashColor = greenGlow
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = greenGlow)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "Add", tint = Color.White)
                                    }
                                }
                            }
                        }

                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardColor),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Log Expense Item", fontWeight = FontWeight.SemiBold, color = textColor)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = itemInput,
                                            onValueChange = { itemInput = it },
                                            label = { Text("Item Name") },
                                            modifier = Modifier.weight(1.3f),
                                            singleLine = true
                                        )
                                        OutlinedTextField(
                                            value = priceInput,
                                            onValueChange = { priceInput = it },
                                            label = { Text("Price (₱)") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f),
                                            singleLine = true
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val price = priceInput.toDoubleOrNull()
                                            if (itemInput.isNotBlank() && price != null && price > 0) {
                                                storage.addEntry(
                                                    ExpenseEntry(
                                                        title = itemInput.trim(),
                                                        amount = -price,
                                                        type = TransactionType.EXPENSE
                                                    )
                                                )
                                                entries = storage.getEntries()
                                                itemInput = ""
                                                priceInput = ""
                                                flashColor = redGlow
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = redGlow),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = "Deduct", tint = Color.White)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Deduct Expense", color = Color.White)
                                    }
                                }
                            }
                        }

                        item {
                            Text("Transaction History (Locked)", fontWeight = FontWeight.SemiBold, color = subTextColor)
                        }

                        items(entries, key = { it.id }) { entry ->
                            val dateStr = SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault())
                                .format(Date(entry.timestamp))
                            val isPositive = entry.type == TransactionType.ADD

                            Card(
                                colors = CardDefaults.cardColors(containerColor = cardColor),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(entry.title, fontWeight = FontWeight.Medium, color = textColor)
                                        Text(dateStr, fontSize = 12.sp, color = subTextColor)
                                    }
                                    Text(
                                        text = if (isPositive) "+₱%.2f".format(entry.amount) else "-₱%.2f".format(-entry.amount),
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPositive) greenGlow else redGlow
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (availableRelease != null) {
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text("Update Available (v${availableRelease!!.tagName})") },
            text = { Text("A new version of Expense Tracker is ready. Do you want to download and install it now?") },
            confirmButton = {
                TextButton(onClick = {
                    val url = availableRelease!!.apkUrl
                    availableRelease = null
                    isDownloading = true
                    scope.launch {
                        UpdateManager.downloadAndInstallApk(context, url) { progress ->
                            downloadProgress = progress
                        }
                        isDownloading = false
                    }
                }) {
                    Text("Update Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) {
                    Text("Later")
                }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete All Expense Logs?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This permanently wipes all logs and resets your balance. Type DELETE below to confirm.")
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it },
                        singleLine = true,
                        placeholder = { Text("Type DELETE") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = deleteConfirmText == "DELETE",
                    onClick = {
                        storage.clearAllEntries()
                        entries = emptyList()
                        showDeleteDialog = false
                    }
                ) {
                    Text("Confirm Delete", color = if (deleteConfirmText == "DELETE") redGlow else Color.Gray)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun PeriodStat(label: String, value: Double, labelColor: Color, green: Color, red: Color) {
    Column {
        Text(label, fontSize = 12.sp, color = labelColor)
        Text(
            text = "₱%.2f".format(value),
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            color = if (value < 0) red else green
        )
    }
}
