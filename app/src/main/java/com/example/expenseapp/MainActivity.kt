package com.example.expenseapp

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricPrompt
import androidx.biometric.BiometricManager

class MainActivity : FragmentActivity() {

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions.entries.all { it.value }
        if (granted) {
            Toast.makeText(this, "SMS Sync Active ✅", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Permission Denied. Scanning will not work.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = ExpenseRepository(this)
        AppDebugLog.i("MainActivity", "onCreate")

        val permissionsRequired = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        val notGranted = permissionsRequired.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (notGranted) {
            requestPermissionsLauncher.launch(permissionsRequired)
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color(0xFF0F111A),
                    surface = Color(0xFF1A1D29),
                    primary = Color(0xFF6C5CE7)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ExpenseAppScreen(repository, ::scanHistoricalSms, { s, e -> promptBiometricAuth(s, e) })
                }
            }
        }
    }

    private suspend fun scanHistoricalSms(repository: ExpenseRepository, daysBack: Int? = null): Int = withContext(Dispatchers.IO) {
        AppDebugLog.i("MainActivity", "Inbox sync started")
        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            AppDebugLog.w("MainActivity", "Inbox sync aborted: READ_SMS missing")
            return@withContext 0
        }

        var addedCount = 0
        val uri = Uri.parse("content://sms/inbox")
        val cursor = contentResolver.query(uri, null, null, null, "date DESC")

        cursor?.use {
            if (it.moveToFirst()) {
                val bodyIndex = it.getColumnIndex("body")
                val dateIndex = it.getColumnIndex("date")
                val addressIndex = it.getColumnIndex("address")
                
                val minTimestamp = daysBack?.let { System.currentTimeMillis() - it * 24L * 60 * 60 * 1000L }
                var scanned = 0
                while (!it.isAfterLast && scanned < 5000) {
                    if (bodyIndex >= 0 && dateIndex >= 0) {
                        val timestamp = it.getLong(dateIndex)
                        if (minTimestamp != null && timestamp < minTimestamp) break
                        
                        val body = it.getString(bodyIndex)
                        val smsAddress = if (addressIndex >= 0) it.getString(addressIndex) else null
                        
                        val prefs = UserPreferences(this@MainActivity)
                        val parsed = ExpenseParser.parseIncomingSms(body, timestamp, smsAddress, prefs.showPromotionalInLedger)
                        if (parsed != null) {
                            if (repository.saveExpense(parsed)) {
                                addedCount++
                            }
                        }
                    }
                    it.moveToNext()
                    scanned++
                }
            }
        }
        AppDebugLog.i("MainActivity", "Inbox sync completed. Added=$addedCount")
        return@withContext addedCount
    }

    private fun promptBiometricAuth(onSuccess: () -> Unit, onError: () -> Unit) {
        val executor = ContextCompat.getMainExecutor(this)
        val biometricPrompt = BiometricPrompt(
            this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError()
                }
            })
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock SpendSync")
            .setSubtitle("Use your device credential to access your ledger")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build()
        biometricPrompt.authenticate(promptInfo)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseAppScreen(
    repository: ExpenseRepository, 
    scanSmsAction: suspend (ExpenseRepository, Int?) -> Int,
    triggerAuth: (onSuccess: () -> Unit, onError: () -> Unit) -> Unit
) {
    val prefs = UserPreferences(LocalContext.current)
    var isAppUnlocked by remember { mutableStateOf(!prefs.isAppLockEnabled) }
    var isAppLockEnabled by remember { mutableStateOf(prefs.isAppLockEnabled) }
    var showBudgetsDialog by remember { mutableStateOf(false) }
    var showSyncDurationPicker by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var categoryBudgets by remember { mutableStateOf(prefs.getCategoryBudgets().toMutableMap()) }

    if (!isAppUnlocked) {
        LaunchedEffect(Unit) {
            triggerAuth({ isAppUnlocked = true }, {})
        }
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0F111A)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🔒", fontSize = 64.sp)
                Spacer(modifier = Modifier.height(16.dp))
                Text("SpendSync is Locked", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(24.dp))
                Button(onClick = { triggerAuth({ isAppUnlocked = true }, {}) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)) {
                    Text("Unlock with Biometrics", color = Color.White)
                }
            }
        }
        return
    }
    
    val context = LocalContext.current
    var expenses by remember { mutableStateOf<List<Expense>>(emptyList()) }
    var isInitialLoading by remember { mutableStateOf(true) }
    
    // UI State
    var currentFilter by remember { mutableStateOf("thisMonth") }
    var sortOption by remember { mutableStateOf("Date ↓") }
    var showOnlyReview by remember { mutableStateOf(false) }
    var detailedMode by remember { mutableStateOf(false) }
    
    // Action State
    var isScanning by remember { mutableStateOf(false) }
    var showDebugPanel by remember { mutableStateOf(false) }
    var selectedExpense by remember { mutableStateOf<Expense?>(null) }
    
    // Advanced Filters State
    var showFilterSheet by remember { mutableStateOf(false) }
    var selectedCategories by remember { mutableStateOf<Set<String>>(emptySet()) }
    var excludedCategories by remember { mutableStateOf<Set<String>>(setOf("Promotional")) }
    var expandedMenu by remember { mutableStateOf(false) }
    var expandedDateMenu by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { repository.getExpenses() }
        expenses = loaded
        isInitialLoading = false
    }

    // CSV Launcher
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val csvStr = StringBuilder("Date,Amount,Merchant_Source,Rule_Category,AI_Category,Payment_Type,SMS_Address,Is_Promotional,Raw_SMS\n")
                repository.getExpenses().forEach { e ->
                    val escapedBody = e.raw.replace("\"", "\"\"").replace("\n", " ")
                    csvStr.append("${e.date},${e.amount},${e.source},${e.ruleCategory},${e.aiCategory},${e.paymentType},${e.smsAddress},${e.isPromotional},\"${escapedBody}\"\n")
                }
                context.contentResolver.openOutputStream(uri)?.use { it.write(csvStr.toString().toByteArray()) }
                withContext(Dispatchers.Main) { Toast.makeText(context, "Exported successfully!", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    // Date range selector state
    var dateRangeState = rememberDateRangePickerState()
    var showDateRangePicker by remember { mutableStateOf(false) }

    fun isDateInWindow(dateStr: String, daysBefore: Int, targetOffset: Int = 0): Boolean {
        return try {
            val df = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val expDate = df.parse(dateStr) ?: return false
            val calTarget = Calendar.getInstance()
            calTarget.add(Calendar.DAY_OF_YEAR, targetOffset)
            val windowTarget = calTarget.time
            
            if (daysBefore == 1) { // Exact day check
                return df.format(expDate) == df.format(windowTarget)
            }
            
            val calStart = Calendar.getInstance()
            calStart.add(Calendar.DAY_OF_YEAR, -daysBefore)
            !expDate.before(calStart.time) && !expDate.after(Calendar.getInstance().time)
        } catch (e: Exception) { false }
    }
    
    fun isMonth(dateStr: String, monthOffset: Int): Boolean {
        return try {
            val df = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val expDate = df.parse(dateStr) ?: return false
            val calExp = Calendar.getInstance().apply { time = expDate }
            val calNow = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset) }
            calExp.get(Calendar.YEAR) == calNow.get(Calendar.YEAR) && calExp.get(Calendar.MONTH) == calNow.get(Calendar.MONTH)
        } catch (e: Exception) { false }
    }

    val baseFilteredExpenses = remember(
        expenses,
        currentFilter,
        selectedCategories,
        excludedCategories,
        sortOption,
        dateRangeState.selectedStartDateMillis,
        dateRangeState.selectedEndDateMillis
    ) {
        val nowStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val byDate = when (currentFilter) {
            "all" -> expenses
            "today" -> expenses.filter { it.date == nowStr }
            "yesterday" -> expenses.filter { isDateInWindow(it.date, 1, -1) }
            "7days" -> expenses.filter { isDateInWindow(it.date, 7) }
            "30days" -> expenses.filter { isDateInWindow(it.date, 30) }
            "thisMonth" -> expenses.filter { isMonth(it.date, 0) }
            "lastMonth" -> expenses.filter { isMonth(it.date, -1) }
            "custom" -> expenses.filter {
                try {
                    val expTime = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(it.date)?.time ?: 0
                    val start = dateRangeState.selectedStartDateMillis ?: 0
                    val end = dateRangeState.selectedEndDateMillis ?: Long.MAX_VALUE
                    expTime in start..end
                } catch(e: Exception) { false }
            }
            else -> expenses.filter { isMonth(it.date, 0) } // Default to this month
        }

        val byCategory = if (selectedCategories.isEmpty()) {
            byDate
        } else {
            byDate.filter { selectedCategories.contains(it.ruleCategory) }
        }
        val byExcludeCategory = if (excludedCategories.isEmpty()) {
            byCategory
        } else {
            byCategory.filter { !excludedCategories.contains(it.ruleCategory) }
        }
        when (sortOption) {
            "Amount ↓" -> byExcludeCategory.sortedByDescending { it.amount }
            "Amount ↑" -> byExcludeCategory.sortedBy { it.amount }
            "Date ↑" -> byExcludeCategory.sortedBy { it.date }
            else -> byExcludeCategory.sortedByDescending { it.date }
        }
    }
    
    val duplicateReviewIds = remember(baseFilteredExpenses) { DuplicateExpenseDetector.duplicateReviewIds(baseFilteredExpenses) }
    val filteredExpenses = remember(baseFilteredExpenses, duplicateReviewIds, showOnlyReview) {
        if (showOnlyReview) baseFilteredExpenses.filter { it.id in duplicateReviewIds } else baseFilteredExpenses
    }

    // Hardwired logic for Promotional: Always exclude from total amount calculation!
    val totalAmount = filteredExpenses.sumOf { exp ->
        if (exp.ruleCategory == "Promotional") 0.0 else exp.amount
    }

    val thisMonthCategorySums = remember(expenses) {
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val calNow = Calendar.getInstance()
        expenses.filter { exp -> 
            try {
                val d = df.parse(exp.date) ?: return@filter false
                val calExp = Calendar.getInstance().apply { time = d }
                calExp.get(Calendar.YEAR) == calNow.get(Calendar.YEAR) && calExp.get(Calendar.MONTH) == calNow.get(Calendar.MONTH)
            } catch(e: Exception) { false }
        }
        .groupBy { it.ruleCategory }
        .mapValues { entry -> entry.value.sumOf { it.amount } }
    }

    if (showDateRangePicker) {
        DatePickerDialog(
            onDismissRequest = { showDateRangePicker = false },
            confirmButton = {
                TextButton(onClick = { showDateRangePicker = false }) { Text("OK", color = Color.White) }
            }
        ) {
            DateRangePicker(state = dateRangeState)
        }
    }

    // Edit/Delete Dialog
    selectedExpense?.let { exp ->
        AlertDialog(
            onDismissRequest = { selectedExpense = null },
            title = { Text("Expense Details", color = Color.White) },
            text = {
                Column {
                    Text("Source: ${exp.source}", fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("AI Prediction: ${exp.aiCategory}", color = Color.Cyan)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Raw Message:\n${exp.raw}", fontSize = 12.sp, color = Color.Gray)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Override Rule Category:", fontSize = 14.sp)
                    
                    val allCategories = listOf("Food", "Grocery", "Leisure", "Flat", "Rent", "Bills", "Transport", "Shopping", "Health", "Investment", "Education", "Software", "Promotional", "Others")
                    LazyRow(modifier = Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allCategories) { cat ->
                            Box(
                                modifier = Modifier
                                    .background(if (exp.ruleCategory == cat) MaterialTheme.colorScheme.primary else Color.DarkGray, RoundedCornerShape(8.dp))
                                    .clickable {
                                        coroutineScope.launch {
                                            withContext(Dispatchers.IO) { repository.updateExpenseCategory(exp.id, cat) }
                                            expenses = withContext(Dispatchers.IO) { repository.getExpenses() }
                                            selectedExpense = null
                                        }
                                    }
                                    .padding(12.dp)
                            ) {
                                Text(cat, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedExpense = null }) { Text("Close", color = Color.White) } },
            dismissButton = {
                TextButton(onClick = {
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) { repository.deleteExpense(exp.id) }
                        expenses = withContext(Dispatchers.IO) { repository.getExpenses() }
                        selectedExpense = null
                    }
                }) { Text("Delete", color = Color.Red) }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showDebugPanel) {
        AlertDialog(
            onDismissRequest = { showDebugPanel = false },
            title = { Text("Runtime Logs", color = Color.White) },
            text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { AppDebugLog.clear() }) { Text("Clear", color = Color.White) }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val rows = AppDebugLog.entries.asReversed()
                        items(rows) { row ->
                            val levelColor = when (row.level) {
                                "E" -> Color(0xFFFF6B6B)
                                "W" -> Color(0xFFFFD166)
                                "I" -> Color(0xFF4ECDC4)
                                else -> Color(0xFFB2BEC3)
                            }
                            Text(text = "[${row.time}] ${row.level}/${row.tag}: ${row.message}", color = levelColor, fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDebugPanel = false }) { Text("Close", color = Color.White) } },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF1A1D29)
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().padding(bottom = 32.dp)) {
                Text("Advanced Filters", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(modifier = Modifier.height(16.dp))
                
                Text("Include Categories", fontSize = 14.sp, color = Color.Gray)
                Spacer(modifier = Modifier.height(8.dp))
                val allCategories = listOf("Food", "Grocery", "Leisure", "Flat", "Rent", "Bills", "Transport", "Shopping", "Health", "Investment", "Education", "Software", "Promotional", "Others")
                
                val chunks = allCategories.chunked(3)
                chunks.forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        rowItems.forEach { cat ->
                            val included = selectedCategories.contains(cat)
                            val excluded = excludedCategories.contains(cat)
                            
                            Box(
                                modifier = Modifier
                                    .background(
                                        when {
                                            included -> MaterialTheme.colorScheme.primary
                                            excluded -> Color(0xFFFF4757).copy(alpha = 0.5f)
                                            else -> Color.DarkGray
                                        },
                                        CircleShape
                                    )
                                    .clickable {
                                        if (included) {
                                            selectedCategories = selectedCategories - cat
                                            excludedCategories = excludedCategories + cat
                                        } else if (excluded) {
                                            excludedCategories = excludedCategories - cat
                                        } else {
                                            selectedCategories = selectedCategories + cat
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(cat, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("💡 Tap once to include (Purple),\ntap again to exclude (Red).", fontSize = 12.sp, color = Color.Gray)
                    TextButton(onClick = { 
                        selectedCategories = emptySet()
                        excludedCategories = emptySet()
                    }) {
                        Text("Reset All", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            // Updated Smart Feed Top Bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp, 30.dp, 20.dp, 0.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SpendSync", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                
                IconButton(onClick = { showSettingsSheet = true }) {
                    Text("⚙️", fontSize = 24.sp, color = Color.White)
                }
            }

            // Time Selector Pill & Total card
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Box {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                        modifier = Modifier.clickable { expandedDateMenu = true }
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            val timeLabel = when (currentFilter) {
                                "all" -> "All Time"
                                "today" -> "Today"
                                "yesterday" -> "Yesterday"
                                "7days" -> "Last 7 Days"
                                "30days" -> "Last 30 Days"
                                "thisMonth" -> "This Month"
                                "lastMonth" -> "Last Month"
                                "custom" -> "Custom Range"
                                else -> "This Month"
                            }
                            Text(timeLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(4.dp))
                            Text("▾", color = Color.White)
                        }
                    }
                    DropdownMenu(
                        expanded = expandedDateMenu,
                        onDismissRequest = { expandedDateMenu = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    ) {
                        val dates = listOf("today" to "Today", "thisMonth" to "This Month", "lastMonth" to "Last Month", "30days" to "Last 30 Days", "all" to "All Time", "custom" to "Custom Range")
                        dates.forEach { (key, label) ->
                            DropdownMenuItem(
                                text = { Text(label, color = Color.White) },
                                onClick = {
                                    expandedDateMenu = false
                                    currentFilter = key
                                    if (key == "custom") showDateRangePicker = true
                                }
                            )
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                Text("Total Spends", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text("₹${String.format("%.2f", totalAmount)}", color = Color(0xFFAFE1AF), fontSize = 42.sp, fontWeight = FontWeight.Bold)
            }

            // Single Smart Row for Filter Chips
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    val activeFilterCount = selectedCategories.size + excludedCategories.size
                    val filterLabel = if (activeFilterCount > 0) "🎛️ Filters ($activeFilterCount)" else "🎛️ Filters"
                    FilterChip(filterLabel, activeFilterCount > 0) { showFilterSheet = true }
                }
                
                item {
                    val sortIcon = if (sortOption.contains("↓")) "↓" else "↑"
                    val sortLabel = if (sortOption.contains("Date")) "Date $sortIcon" else "Amount $sortIcon"
                    FilterChip("Sort: $sortLabel", false) {
                        sortOption = when (sortOption) {
                            "Date ↓" -> "Date ↑"
                            "Date ↑" -> "Amount ↓"
                            "Amount ↓" -> "Amount ↑"
                            else -> "Date ↓"
                        }
                    }
                }

                categoryBudgets.forEach { (cat, limit) ->
                    val spent = thisMonthCategorySums[cat] ?: 0.0
                    if (limit > 0 && spent > limit) {
                        item {
                            Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFFFF4757).copy(alpha = 0.2f)) {
                                Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("⚠️", fontSize = 12.sp)
                                    Spacer(Modifier.width(4.dp))
                                    Text("$cat Exceeded", color = Color(0xFFFF4757), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
                
                if (duplicateReviewIds.isNotEmpty()) {
                    item {
                        Surface(
                            shape = CircleShape,
                            color = if (showOnlyReview) Color(0xFFFFD166) else Color(0xFFFFD166).copy(alpha = 0.2f),
                            modifier = Modifier.clickable { showOnlyReview = !showOnlyReview }
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("⚠️", fontSize = 12.sp)
                                Spacer(Modifier.width(4.dp))
                                Text("Review (${duplicateReviewIds.size})", color = if (showOnlyReview) Color.Black else Color(0xFFFFD166), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
                
                // Add Quick Filter for high volume dynamic
                if (selectedCategories.isEmpty() && excludedCategories.isEmpty()) {
                    val topCategories = listOf("Food", "Grocery", "Transport")
                    items(topCategories) { cat ->
                        FilterChip(cat, false) { selectedCategories = setOf(cat) }
                    }
                }
            }

            // List
            if (isInitialLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredExpenses.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("✨", fontSize = 48.sp)
                                Spacer(modifier = Modifier.height(16.dp))
                                Text("Welcome to SpendSync!", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    "Tap the 3 dots (⋮) in the top right to\nSync your Inbox and automatically categorize\nyour past transactions natively on-device.",
                                    color = Color.Gray,
                                    fontSize = 15.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    lineHeight = 22.sp
                                )
                            }
                        }
                    } else {
                        items(filteredExpenses) { exp ->
                            val isReviewCandidate = exp.id in duplicateReviewIds
                            ExpenseItem(exp, detailedMode, isReviewCandidate) { selectedExpense = exp }
                        }
                        // Bottom padding for FAB space
                        item { Spacer(modifier = Modifier.height(80.dp)) }
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }, containerColor = Color(0xFF1A1D29)) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp).padding(bottom = 24.dp)) {
                Text("Settings", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(24.dp))
                
                Text("GENERAL", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(onClick = { showSettingsSheet = false; showSyncDurationPicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) { Text("🔄 Sync Inbox", color = Color.White, fontSize = 16.sp) }
                }
                TextButton(onClick = { showSettingsSheet = false; showBudgetsDialog = true }, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) { Text("🎯 Manage Budgets", color = Color.White, fontSize = 16.sp) }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🔒 Require App Lock", color = Color.White, fontSize = 16.sp)
                    Switch(checked = isAppLockEnabled, onCheckedChange = { isAppLockEnabled = it; prefs.isAppLockEnabled = it })
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                Text("DEVELOPER", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("📊 Toggle UI Detail Mode", color = Color.White, fontSize = 16.sp)
                    Switch(checked = detailedMode, onCheckedChange = { detailedMode = it })
                }
                TextButton(onClick = { showSettingsSheet = false; createDocumentLauncher.launch("expenses_${System.currentTimeMillis()}.csv") }, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) { Text("💾 Export Ledger to CSV", color = Color.White, fontSize = 16.sp) }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🐞 Enable Runtime Logging", color = Color.White, fontSize = 16.sp)
                    Switch(checked = AppDebugLog.enabled, onCheckedChange = { AppDebugLog.enabled = it })
                }
                TextButton(onClick = { showSettingsSheet = false; showDebugPanel = true }, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) { Text("📋 View Runtime Logs", color = Color.White, fontSize = 16.sp) }
                }
            }
        }
    }

    if (showSyncDurationPicker) {
        AlertDialog(
            onDismissRequest = { showSyncDurationPicker = false },
            containerColor = Color(0xFF1A1D29),
            title = { Text("Sync Inbox", color = Color.White) },
            text = { Text("How far back in your SMS history should SpendSync scan?", color = Color.Gray) },
            confirmButton = {},
            dismissButton = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val syncOptions = listOf("Today" to 1, "Last 7 Days" to 7, "All Time" to null)
                    syncOptions.forEach { (label, daysBack) ->
                        TextButton(onClick = {
                            showSyncDurationPicker = false
                            if (!isScanning) {
                                isScanning = true
                                coroutineScope.launch {
                                    Toast.makeText(context, "Scanning mailbox...", Toast.LENGTH_SHORT).show()
                                    val added = scanSmsAction(repository, daysBack)
                                    expenses = repository.getExpenses()
                                    isScanning = false
                                    Toast.makeText(context, "Found $added past expenses!", Toast.LENGTH_LONG).show()
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(label, color = MaterialTheme.colorScheme.primary, fontSize = 16.sp) }
                    }
                    TextButton(onClick = { showSyncDurationPicker = false }, modifier = Modifier.fillMaxWidth()) { Text("Cancel", color = Color.Gray) }
                }
            }
        )
    }

    if (showBudgetsDialog) {
        val predefinedCategories = listOf("Food", "Grocery", "Transport", "Investment", "Shopping", "Entertainment", "Utility", "Rent", "Salary", "Promotional")
        AlertDialog(
            onDismissRequest = { showBudgetsDialog = false },
            containerColor = Color(0xFF1A1D29),
            title = { Text("Manage Budgets", color = Color.White) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    item { Text("Enter a monthly ₹ limit. Leave empty or 0 to disable.", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp)) }
                    items(predefinedCategories) { cat ->
                        var textValue by remember { mutableStateOf(if ((categoryBudgets[cat] ?: 0.0) > 0.0) categoryBudgets[cat]!!.toInt().toString() else "") }
                        OutlinedTextField(
                            value = textValue,
                            onValueChange = { 
                                textValue = it 
                                val amount = it.toDoubleOrNull() ?: 0.0
                                categoryBudgets[cat] = amount
                            },
                            label = { Text(cat, color = Color.Gray) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { 
                    prefs.saveCategoryBudgets(categoryBudgets)
                    showBudgetsDialog = false 
                }) { Text("Save Budgets", color = MaterialTheme.colorScheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showBudgetsDialog = false }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}

@Composable
fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(if (selected) Color.White else MaterialTheme.colorScheme.surface, shape = CircleShape)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(text = text, color = if (selected) Color.Black else Color.White, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp)
    }
}

@Composable
fun ExpenseItem(expense: Expense, detailedMode: Boolean, isReviewCandidate: Boolean, onClick: () -> Unit) {
    val icons = mapOf(
        "Food" to "🍔", "Grocery" to "🛒", "Leisure" to "🍿",
        "Flat" to "🏢",
        "Rent" to "🏠", "Bills" to "💡", "Transport" to "🚗",
        "Shopping" to "🛍️", "Health" to "💊", "Investment" to "📈",
        "Education" to "📚", "Software" to "💻", "Promotional" to "📢", "Others" to "💳"
    )
    val cardColor = when {
        isReviewCandidate -> Color(0xFF3E2C1C)
        expense.ruleCategory == "Promotional" -> Color(0xFF2C2445)
        else -> MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Row(modifier = Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(48.dp).background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(text = icons[expense.ruleCategory] ?: "💳", fontSize = 24.sp)
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (detailedMode) {
                    Text(expense.source, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = Color.White)
                    Spacer(modifier = Modifier.height(2.dp))
                    val tags = buildList {
                        if (isReviewCandidate) add("Review")
                        if (expense.ruleCategory == "Promotional") add("Promotional")
                    }.joinToString(" • ")
                    Text(
                        if (tags.isBlank()) "${expense.ruleCategory} (AI: ${expense.aiCategory})" else "${expense.ruleCategory} (AI: ${expense.aiCategory}) • $tags",
                        fontSize = 12.sp,
                        color = if (isReviewCandidate) Color(0xFFFFD166) else Color.Cyan
                    )
                    Text("${expense.paymentType} • ${expense.date}", fontSize = 12.sp, color = Color.Gray)
                } else {
                    Text(expense.ruleCategory, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = Color.White)
                    Spacer(modifier = Modifier.height(4.dp))
                    val microTag = when {
                        isReviewCandidate -> "Needs Review"
                        expense.ruleCategory == "Promotional" -> "Promotional"
                        else -> expense.paymentType
                    }
                    Text(microTag, fontSize = 12.sp, color = if (isReviewCandidate) Color(0xFFFFD166) else Color.Gray)
                }
            }
            Text("₹${String.format("%.2f", expense.amount)}", fontWeight = FontWeight.Bold, color = Color(0xFFFF4757))
        }
    }


}
