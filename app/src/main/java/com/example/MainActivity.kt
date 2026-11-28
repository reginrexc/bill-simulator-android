package com.example

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.*
import com.example.cloud.FirestoreSyncRepository
import com.example.cloud.attemptAutoSignIn
import com.example.cloud.authStateFlow
import com.example.cloud.onGoogleSignInClicked
import com.example.cloud.signOutWithCleanup
import com.example.data.AppDatabase
import com.example.data.BillingRepository
import com.example.data.ORPHAN_CYCLE_DAYS_THRESHOLD
import com.example.data.billingSortKey
import com.example.data.calculateActiveCycle
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ThemeManager
import com.example.ui.theme.ThemeProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class InputField {
    PREV_READING, CURRENT_READING, NONE
}

data class CalculatorState(
    val previousReading: String = "",
    val currentReading: String = "",
    val daysElapsed: String = "1",
    val daysInMonth: String = "30",
    val isOrphanCycle: Boolean = false,
    val cycleStartLabel: String = "",
    val activeField: InputField = InputField.CURRENT_READING,
    val showSettings: Boolean = false,
    val baseRate: Double? = null,
    val baseMonth: String = "",
    val baseConsumed: Double? = null,
    val baseAmount: Double? = null
) {
    val previousRate: Double?
        get() = baseRate

    val kwConsumedSoFar: Double?
        get() {
            val prev = previousReading.toDoubleOrNull()
            val curr = currentReading.toDoubleOrNull()
            if (prev != null && curr != null) return curr - prev
            return null
        }

    val runningBill: Double?
        get() {
            val kw = kwConsumedSoFar
            val rate = previousRate
            if (kw != null && rate != null) return kw * rate
            return null
        }

    val dailyKwRate: Double?
        get() {
            val kw = kwConsumedSoFar
            val days = daysElapsed.toDoubleOrNull()
            if (kw != null && days != null && days > 0) return kw / days
            return null
        }

    val projectedMonthlyKw: Double?
        get() {
            if (isOrphanCycle) return null
            val daily = dailyKwRate
            val days = daysInMonth.toDoubleOrNull()
            if (daily != null && days != null) return daily * days
            return null
        }

    val projectedMonthlyBill: Double?
        get() {
            if (isOrphanCycle) return null
            val projectedKw = projectedMonthlyKw
            val rate = previousRate
            if (projectedKw != null && rate != null) return projectedKw * rate
            return null
        }
}

class CalculatorViewModel : ViewModel() {
    private val _state = MutableStateFlow(CalculatorState())
    val state: StateFlow<CalculatorState> = _state.asStateFlow()

    fun setActiveField(field: InputField) {
        _state.value = _state.value.copy(activeField = field)
    }

    fun toggleSettings(show: Boolean) {
        _state.value = _state.value.copy(showSettings = show)
    }

    fun updateBaseBill(month: String, consumed: Double, amount: Double, rate: Double?, prevReading: String) {
        _state.value = _state.value.copy(
            baseMonth = month,
            baseConsumed = consumed,
            baseAmount = amount,
            baseRate = rate,
            previousReading = prevReading
        )
    }

    fun clearBaseBill() {
        _state.value = _state.value.copy(
            baseMonth = "",
            baseConsumed = null,
            baseAmount = null,
            baseRate = null,
            previousReading = ""
        )
    }

    fun updateDates(
        elapsed: String,
        inMonth: String,
        isOrphan: Boolean = false,
        cycleStartLabel: String = ""
    ) {
        _state.value = _state.value.copy(
            daysElapsed = elapsed,
            daysInMonth = inMonth,
            isOrphanCycle = isOrphan,
            cycleStartLabel = cycleStartLabel
        )
    }

    fun onKeyPress(key: String) {
        val current = _state.value
        val field = current.activeField
        if (field == InputField.NONE) return

        val currentValue = when (field) {
            InputField.PREV_READING -> current.previousReading
            InputField.CURRENT_READING -> current.currentReading
            else -> ""
        }

        val newValue = when (key) {
            "BACKSPACE" -> if (currentValue.isNotEmpty()) currentValue.dropLast(1) else ""
            "." -> if (currentValue.contains(".")) currentValue else currentValue + key
            else -> currentValue + key
        }

        _state.value = when (field) {
            InputField.PREV_READING -> current.copy(previousReading = newValue)
            InputField.CURRENT_READING -> current.copy(currentReading = newValue)
            else -> current
        }
    }
}

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                val credentialManager = remember(context) { CredentialManager.create(context) }

                val calcViewModel: CalculatorViewModel = viewModel()
                val billingViewModel: BillingViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer {
                            val app = checkNotNull(this[APPLICATION_KEY]) {
                                "APPLICATION_KEY missing from CreationExtras"
                            }
                            val db = AppDatabase.getDatabase(app)
                            val firestoreDb = FirebaseFirestore.getInstance(
                                app.getString(R.string.firestore_database_id)
                            )
                            val prefs = app.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                            BillingViewModel(
                                repository = BillingRepository(db.billingDao()),
                                syncRepository = FirestoreSyncRepository(firestoreDb),
                                sharedPrefs = prefs
                            )
                        }
                    }
                )

                val currentUser by Firebase.auth.authStateFlow()
                    .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

                LaunchedEffect(Unit) {
                    attemptAutoSignIn(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {},
                        onUnauthenticated = {},
                        scope = scope
                    )
                }

                LaunchedEffect(currentUser?.uid) {
                    val user = currentUser
                    if (user != null) {
                        billingViewModel.startCloudSync(user.uid, user.email)
                    } else {
                        billingViewModel.stopCloudSync()
                    }
                }

                val calcState by calcViewModel.state.collectAsStateWithLifecycle()
                val syncState by billingViewModel.syncState.collectAsStateWithLifecycle()

                val navController = rememberNavController()

                if (calcState.showSettings) {
                    SettingsDialog(
                        syncState = syncState,
                        signedInEmail = currentUser?.email,
                        isSignedIn = currentUser != null,
                        onThemeSelected = { profile ->
                            ThemeManager.setTheme(profile, context)
                            billingViewModel.onThemeChanged(profile)
                        },
                        onRetrySync = { billingViewModel.retryPendingSync() },
                        onSignInSuccess = {},
                        onSignOut = {
                            signOutWithCleanup(
                                credentialManager = credentialManager,
                                scope = scope,
                                beforeSignOut = { billingViewModel.stopCloudSync() }
                            )
                        },
                        onDismiss = { calcViewModel.toggleSettings(false) }
                    )
                }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                            CenterAlignedTopAppBar(
                                title = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ElectricBolt,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Text(
                                            "Bill Simulator",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    titleContentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                actions = {
                                    FilledTonalIconButton(
                                        onClick = { calcViewModel.toggleSettings(true) },
                                        modifier = Modifier.testTag("settings_button"),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    ) {
                                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                                    }
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    },
                    bottomBar = {
                        val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                tonalElevation = 0.dp
                            ) {
                                NavigationBarItem(
                                    modifier = Modifier.testTag("nav_simulator"),
                                    icon = {
                                        Icon(
                                            if (currentRoute == "simulator") Icons.Filled.Home else Icons.Outlined.Home,
                                            contentDescription = "Simulator"
                                        )
                                    },
                                    label = { Text("Simulator") },
                                    selected = currentRoute == "simulator",
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    onClick = {
                                        if (currentRoute != "simulator") {
                                            navController.navigate("simulator") {
                                                popUpTo(navController.graph.startDestinationId)
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                )
                                NavigationBarItem(
                                    modifier = Modifier.testTag("nav_billing"),
                                    icon = {
                                        Icon(
                                            if (currentRoute == "billing") Icons.AutoMirrored.Filled.ReceiptLong else Icons.AutoMirrored.Outlined.ReceiptLong,
                                            contentDescription = "Billing"
                                        )
                                    },
                                    label = { Text("Billing") },
                                    selected = currentRoute == "billing",
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    onClick = {
                                        if (currentRoute != "billing") {
                                            navController.navigate("billing") {
                                                popUpTo(navController.graph.startDestinationId)
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                )
                                NavigationBarItem(
                                    modifier = Modifier.testTag("nav_analysis"),
                                    icon = {
                                        Icon(
                                            if (currentRoute == "analysis") Icons.Filled.Analytics else Icons.Outlined.Analytics,
                                            contentDescription = "Analysis"
                                        )
                                    },
                                    label = { Text("Analysis") },
                                    selected = currentRoute == "analysis",
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    onClick = {
                                        if (currentRoute != "analysis") {
                                            navController.navigate("analysis") {
                                                popUpTo(navController.graph.startDestinationId)
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "simulator",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("simulator") {
                            BillSimulatorScreen(viewModel = calcViewModel, billingViewModel = billingViewModel)
                        }
                        composable("billing") {
                            BillingScreen(viewModel = billingViewModel)
                        }
                        composable("analysis") {
                            AnalysisScreen(viewModel = billingViewModel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(
    syncState: SyncState,
    signedInEmail: String?,
    isSignedIn: Boolean,
    onThemeSelected: (ThemeProfile) -> Unit,
    onRetrySync: () -> Unit = {},
    onSignInSuccess: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var authLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    val currentTheme by ThemeManager.currentTheme.collectAsStateWithLifecycle()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {

                Text("Theme Profile", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeProfile.entries.forEach { profile ->
                        FilterChip(
                            selected = currentTheme == profile,
                            onClick = { onThemeSelected(profile) },
                            label = { Text(profile.label) },
                            modifier = Modifier.testTag("theme_chip_${profile.name.lowercase()}")
                        )
                    }
                }

                Text("Cloud Sync", style = MaterialTheme.typography.titleSmall)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    !isSignedIn -> Icons.Filled.CloudOff
                                    syncState is SyncState.Partial -> Icons.Filled.CloudSync
                                    else -> Icons.Filled.CloudDone
                                },
                                contentDescription = null,
                                tint = when {
                                    !isSignedIn -> MaterialTheme.colorScheme.onSurfaceVariant
                                    syncState is SyncState.Partial || syncState is SyncState.Error -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = when (syncState) {
                                    is SyncState.LocalOnly -> "Local-only storage (sign in to sync)"
                                    is SyncState.Syncing -> "Uploading & syncing ${syncState.email ?: "account"}..."
                                    is SyncState.Synced -> "Synced (${syncState.cloudCount} cloud records) • ${syncState.email ?: signedInEmail ?: ""}"
                                    is SyncState.Partial -> "Synced (${syncState.cloudCount} cloud records) • ${syncState.pendingCount} pending upload"
                                    is SyncState.Error -> "Sync error: ${syncState.message}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (syncState is SyncState.Error || syncState is SyncState.Partial) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }

                        if (syncState is SyncState.Partial && !syncState.lastError.isNullOrBlank()) {
                            Text(
                                text = "Last upload issue: ${syncState.lastError}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!authError.isNullOrBlank()) {
                            Text(
                                text = authError!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (isSignedIn) {
                            if (syncState is SyncState.Partial || syncState is SyncState.Error) {
                                FilledTonalButton(
                                    onClick = onRetrySync,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("retry_sync_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry Sync")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    authError = null
                                    onSignOut()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sign_out_button")
                            ) {
                                Text("Sign out")
                            }
                        } else {
                            Button(
                                onClick = {
                                    authError = null
                                    authLoading = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        onAuthSuccess = {
                                            authLoading = false
                                            onSignInSuccess()
                                        },
                                        onAuthError = { msg ->
                                            authLoading = false
                                            authError = msg
                                        },
                                        scope = scope,
                                        onAuthCancelled = {
                                            authLoading = false
                                        }
                                    )
                                },
                                enabled = !authLoading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("google_sign_in_button")
                            ) {
                                if (authLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("Sign in with Google")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("settings_save_button")
            ) {
                Text("Save")
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun BillSimulatorScreen(
    modifier: Modifier = Modifier,
    viewModel: CalculatorViewModel,
    billingViewModel: BillingViewModel
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val billings by billingViewModel.allBillings.collectAsStateWithLifecycle()
    var showAddBillDialog by remember { mutableStateOf(false) }

    // Automatically fetch the latest active (non-voided, non-reversal) bill by actual reading date
    val latestBill = remember(billings) {
        billings
            .filter { !it.isVoided && !it.isReversal }
            .maxByOrNull { billingSortKey(it) }
    }

    LaunchedEffect(latestBill) {
        if (latestBill != null) {
            val consumed = latestBill.currentKwh - latestBill.prevKwh
            val rate = if (consumed > 0) latestBill.totalAmount / consumed else null
            viewModel.updateBaseBill(
                month = "${latestBill.month} ${latestBill.year}",
                consumed = consumed,
                amount = latestBill.totalAmount,
                rate = rate,
                prevReading = latestBill.currentKwh.toString().let { if (it.endsWith(".0")) it.dropLast(2) else it }
            )
        } else {
            viewModel.clearBaseBill()
        }
    }

    LaunchedEffect(latestBill) {
        val activeCycle = calculateActiveCycle(latestBill = latestBill)
        viewModel.updateDates(
            elapsed = activeCycle.daysElapsed.toString(),
            inMonth = activeCycle.projectedCycleDays.toString(),
            isOrphan = activeCycle.isOrphan,
            cycleStartLabel = activeCycle.cycleStartLabel
        )
    }

    if (showAddBillDialog) {
        AddBillingDialog(
            billingToEdit = null,
            billings = billings,
            onDismiss = { showAddBillDialog = false },
            onSave = { _, month, year, readingDay, prev, curr, total ->
                billingViewModel.addBilling(month, year, readingDay, prev, curr, total)
                showAddBillDialog = false
            }
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val availableHeight = maxHeight
        val keypadButtonHeight = (availableHeight * 0.076f).coerceIn(48.dp, 62.dp)
        val keypadSpacing = (availableHeight * 0.011f).coerceIn(6.dp, 12.dp)
        val keypadVerticalPad = (availableHeight * 0.012f).coerceIn(8.dp, 14.dp)
        val isTallScreen = availableHeight >= 680.dp

        Column(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
                val upperHeight = maxHeight
                val verticalGap = (upperHeight * 0.022f).coerceIn(6.dp, 16.dp)
                val cardPadding = (upperHeight * 0.023f).coerceIn(8.dp, 16.dp)
                val heroMinHeight = (upperHeight * 0.34f).coerceIn(124.dp, 210.dp)
                val inputMinHeight = (upperHeight * 0.145f).coerceIn(58.dp, 86.dp)

                Column(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = verticalGap),
                    verticalArrangement = Arrangement.spacedBy(verticalGap)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { viewModel.toggleSettings(true) }
                                .testTag("prev_reading_card"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(cardPadding),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ElectricBolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        "Previous Reading",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    "${state.previousReading.ifEmpty { "--" }} kWh",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { viewModel.toggleSettings(true) },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(cardPadding),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Speed,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        "Average Rate",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    "${formatNumber(state.previousRate, 2).let { if (it == "--") "--" else it }} /kWh",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(cardPadding),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (state.isOrphanCycle) MaterialTheme.colorScheme.errorContainer
                                                else MaterialTheme.colorScheme.primaryContainer
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CalendarToday,
                                            contentDescription = null,
                                            tint = if (state.isOrphanCycle) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "Billing Cycle",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (state.isOrphanCycle) {
                                            Text(
                                                "${state.daysElapsed} days (Orphan >${ORPHAN_CYCLE_DAYS_THRESHOLD}d)",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                            Text(
                                                "Since ${state.cycleStartLabel} • Add a new bill to resume projections",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        } else {
                                            Text(
                                                "${state.daysElapsed} of ${state.daysInMonth} days",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            if (state.cycleStartLabel.isNotEmpty()) {
                                                Text(
                                                    "Since ${state.cycleStartLabel}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }

                                FilledTonalButton(
                                    onClick = { showAddBillDialog = true },
                                    modifier = Modifier.testTag("add_bill_shortcut_button"),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Add Bill", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            if (!state.isOrphanCycle) {
                                val elapsedF = state.daysElapsed.toFloatOrNull() ?: 0f
                                val totalF = (state.daysInMonth.toFloatOrNull() ?: 1f).coerceAtLeast(1f)
                                val progress = (elapsedF / totalF).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }
                    }

                    InputFieldCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = inputMinHeight)
                            .testTag("current_reading_input"),
                        label = "Current Reading",
                        value = state.currentReading,
                        unit = "kWh",
                        isActive = state.activeField == InputField.CURRENT_READING,
                        verticalPadding = cardPadding,
                        onClick = { viewModel.setActiveField(InputField.CURRENT_READING) }
                    )

                    var showDetails by remember { mutableStateOf(false) }

                    if (showDetails) {
                        androidx.compose.ui.window.Dialog(onDismissRequest = { showDetails = false }) {
                            ResultsCard(state = state)
                        }
                    }

                    var showHelpDialog by remember { mutableStateOf(false) }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = heroMinHeight),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = heroMinHeight)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                                            MaterialTheme.colorScheme.surface
                                        )
                                    )
                                )
                                .padding(horizontal = 16.dp, vertical = cardPadding)
                        ) {
                            IconButton(
                                onClick = { showHelpDialog = true },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(48.dp)
                                    .testTag("help_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Info,
                                    contentDescription = "Reading Checklist Help",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.Center),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "RUNNING BILL",
                                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.6.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                val billAmount = state.runningBill
                                if (billAmount != null && billAmount < 0) {
                                    Text(
                                        "Invalid Reading",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                } else {
                                    Text(
                                        formatCurrency(billAmount),
                                        style = if (isTallScreen) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displayMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                FilledTonalButton(
                                    onClick = { showDetails = true },
                                    modifier = Modifier.testTag("view_details_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
                                ) {
                                    Text("View Details", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    if (showHelpDialog) {
                        AlertDialog(
                            onDismissRequest = { showHelpDialog = false },
                            title = { Text("Reading Checklist", style = MaterialTheme.typography.titleMedium) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("• Ensure that the current reading is greater than the previous kWh from your last bill.")
                                    Text("• Check if your Base Rate is correctly formatted.")
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showHelpDialog = false }) {
                                    Text("Got it")
                                }
                            },
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    NumericKeypad(
                        onKeyPress = { viewModel.onKeyPress(it) },
                        buttonHeight = keypadButtonHeight,
                        keySpacing = keypadSpacing,
                        verticalPadding = keypadVerticalPad,
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun InputFieldCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    unit: String,
    isActive: Boolean,
    verticalPadding: androidx.compose.ui.unit.Dp = 12.dp,
    onClick: () -> Unit
) {
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val labelColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val borderStroke = if (isActive) {
        BorderStroke(1.8.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Card(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(20.dp),
        border = borderStroke
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = verticalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = labelColor
                )
                Text(
                    text = value.ifEmpty { "0" },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Surface(
                color = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun ResultsCard(state: CalculatorState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Simulation Breakdown",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ResultRow("Consumed So Far", formatNumber(state.kwConsumedSoFar), "kWh")
            ResultRow("Running Bill", formatCurrency(state.runningBill), "")
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ResultRow("Daily Average", formatNumber(state.dailyKwRate, 2), "kWh/d")
            ResultRow("Projected Usage", formatNumber(state.projectedMonthlyKw), "kWh")

            Spacer(modifier = Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Projected Bill",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                    Text(
                        text = formatCurrency(state.projectedMonthlyBill),
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (state.isOrphanCycle) {
                        Text(
                            text = "Projection paused: last bill > $ORPHAN_CYCLE_DAYS_THRESHOLD days old",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ResultRow(label: String, value: String, unit: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            if (unit.isNotEmpty()) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

fun formatNumber(value: Double?, decimals: Int = 2): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "--"
    return String.format(Locale.getDefault(), "%.${decimals}f", value)
}

fun formatCurrency(value: Double?): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "--"
    return String.format(Locale.getDefault(), "%.2f", value)
}

@Composable
fun NumericKeypad(
    onKeyPress: (String) -> Unit,
    modifier: Modifier = Modifier,
    buttonHeight: androidx.compose.ui.unit.Dp = 48.dp,
    keySpacing: androidx.compose.ui.unit.Dp = 8.dp,
    verticalPadding: androidx.compose.ui.unit.Dp = 10.dp
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf(".", "0", "BACKSPACE")
    )

    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(keySpacing)
    ) {
        rows.forEach { rowKeys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(keySpacing)
            ) {
                rowKeys.forEach { key ->
                    KeypadButton(
                        key = key,
                        onClick = { onKeyPress(key) },
                        buttonHeight = buttonHeight,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun KeypadButton(
    key: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonHeight: androidx.compose.ui.unit.Dp = 48.dp
) {
    val isAction = key == "BACKSPACE"
    Button(
        onClick = onClick,
        modifier = modifier
            .height(buttonHeight)
            .testTag("keypad_key_${key.lowercase()}"),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isAction) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
            contentColor = if (isAction) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
        ),
        shape = RoundedCornerShape(12.dp),
        border = if (!isAction) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        contentPadding = PaddingValues(0.dp),
        elevation = null
    ) {
        if (key == "BACKSPACE") {
            Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
        } else {
            Text(
                text = key,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
