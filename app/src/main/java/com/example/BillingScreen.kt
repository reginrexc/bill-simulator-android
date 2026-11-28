package com.example

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.BILLING_MONTHS
import com.example.data.Billing
import com.example.data.ORPHAN_CYCLE_DAYS_THRESHOLD
import com.example.data.billingSortKey
import com.example.data.clampedReadingDay
import com.example.data.daysBetweenBillings
import com.example.data.daysInCalendarMonth
import com.example.data.monthIndexOf
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillingScreen(modifier: Modifier = Modifier, viewModel: BillingViewModel) {
    val billings by viewModel.allBillings.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var billingToEdit by remember { mutableStateOf<Billing?>(null) }
    var billingToVoid by remember { mutableStateOf<Billing?>(null) }
    var selectedYearFilter by remember { mutableStateOf<Int?>(null) }

    val availableYears = remember(billings) {
        billings.map { it.year }.distinct().sortedDescending()
    }
    LaunchedEffect(availableYears) {
        if (selectedYearFilter != null && selectedYearFilter !in availableYears) {
            selectedYearFilter = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (billings.isEmpty()) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .align(Alignment.Center)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    "No billing records yet.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    "Tap + below to log your first utility bill.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            val activeChronological = remember(billings) {
                billings
                    .filter { !it.isVoided && !it.isReversal }
                    .sortedWith(compareBy({ billingSortKey(it) }, { it.timestamp }, { it.id }))
            }
            val sortedNewestFirst = remember(billings) {
                billings.sortedWith(
                    compareByDescending<Billing> { billingSortKey(it) }
                        .thenByDescending { it.timestamp }
                        .thenByDescending { it.id }
                )
            }
            val displayedBillings = remember(sortedNewestFirst, selectedYearFilter) {
                if (selectedYearFilter == null) sortedNewestFirst
                else sortedNewestFirst.filter { it.year == selectedYearFilter }
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedYearFilter == null,
                        onClick = { selectedYearFilter = null },
                        label = { Text("All (${sortedNewestFirst.size})") },
                        modifier = Modifier.testTag("year_filter_all")
                    )
                    availableYears.forEach { year ->
                        val count = sortedNewestFirst.count { it.year == year }
                        FilterChip(
                            selected = selectedYearFilter == year,
                            onClick = { selectedYearFilter = year },
                            label = { Text("$year ($count)") },
                            modifier = Modifier.testTag("year_filter_$year")
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(displayedBillings, key = { "${it.id}_${it.remoteId}" }) { billing ->
                        val previousActiveBilling = if (!billing.isVoided && !billing.isReversal) {
                            val activeIdx = activeChronological.indexOfFirst { it.id == billing.id }
                            if (activeIdx > 0) activeChronological[activeIdx - 1] else null
                        } else {
                            null
                        }

                        BillingCard(
                            billing = billing,
                            previousBilling = previousActiveBilling,
                            onEdit = {
                                if (!billing.isVoided && !billing.isReversal) {
                                    billingToEdit = billing
                                    showAddDialog = true
                                }
                            },
                            onVoid = {
                                if (!billing.isVoided && !billing.isReversal) {
                                    billingToVoid = billing
                                }
                            }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_billing_fab"),
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add Billing")
        }

        if (billingToVoid != null) {
            val target = billingToVoid!!
            AlertDialog(
                onDismissRequest = { billingToVoid = null },
                title = { Text("Void Billing Record?") },
                text = {
                    Text(
                        "Voiding ${target.month} ${target.year} keeps the original record marked Voided and creates a reversal entry for audit history. It will be excluded from simulator calculations and charts."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.voidBilling(target)
                            billingToVoid = null
                        },
                        modifier = Modifier.testTag("confirm_void_button")
                    ) {
                        Text("Void & Reverse", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { billingToVoid = null }) {
                        Text("Cancel")
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface
            )
        }

        if (showAddDialog) {
            AddBillingDialog(
                billingToEdit = billingToEdit,
                billings = billings,
                onDismiss = {
                    showAddDialog = false
                    billingToEdit = null
                },
                onSave = { id, month, year, readingDay, prev, curr, total ->
                    if (id != null && billingToEdit != null) {
                        viewModel.updateBilling(
                            billingToEdit!!.copy(
                                month = month,
                                year = year,
                                readingDay = readingDay,
                                prevKwh = prev,
                                currentKwh = curr,
                                totalAmount = total
                            )
                        )
                    } else {
                        viewModel.addBilling(month, year, readingDay, prev, curr, total)
                    }
                    showAddDialog = false
                    billingToEdit = null
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillingCard(
    billing: Billing,
    previousBilling: Billing?,
    onEdit: () -> Unit,
    onVoid: () -> Unit
) {
    val isAuditEntry = billing.isVoided || billing.isReversal
    val currentUsage = billing.currentKwh - billing.prevKwh
    val effectiveRate = if (!billing.isReversal && currentUsage > 0) billing.totalAmount / currentUsage else null

    Card(
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = if (isAuditEntry) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(enabled = !isAuditEntry) { onEdit() }
            .alpha(if (billing.isVoided) 0.78f else 1f)
            .testTag("billing_card_${billing.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${billing.month} ${billing.year}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDecoration = if (billing.isVoided) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            "Read: ${billing.month} ${billing.readingDay}, ${billing.year}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (billing.isVoided) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                "VOIDED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    } else if (billing.isReversal) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                "REVERSAL",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (!isAuditEntry) {
                    IconButton(
                        onClick = onVoid,
                        modifier = Modifier.testTag("void_bill_${billing.id}")
                    ) {
                        Icon(
                            Icons.Outlined.Block,
                            contentDescription = "Void Bill",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.background,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Usage", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("$currentUsage kWh", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.background,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Amount", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            String.format(Locale.getDefault(), "%.2f", billing.totalAmount),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (billing.isReversal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (effectiveRate != null) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Effective Rate", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${String.format(Locale.getDefault(), "%.2f", effectiveRate)} /kWh",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Box(modifier = Modifier.padding(12.dp)) {
                    if (billing.isVoided) {
                        Text(
                            "Voided record — reversed in audit history and excluded from active cycle projections and analytics.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontStyle = FontStyle.Italic
                        )
                    } else if (billing.isReversal) {
                        Text(
                            "Reversal adjustment entry (${String.format(Locale.getDefault(), "%.2f", billing.totalAmount)}) offsetting a voided bill.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontStyle = FontStyle.Italic
                        )
                    } else if (previousBilling != null) {
                        val daysLapsed = daysBetweenBillings(previousBilling, billing)
                        val dayLabel = if (daysLapsed == 1) "day" else "days"
                        val isOrphanGap = daysLapsed > ORPHAN_CYCLE_DAYS_THRESHOLD

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Cycle: $daysLapsed $dayLabel (${previousBilling.month} ${previousBilling.readingDay} – ${billing.month} ${billing.readingDay})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (daysLapsed > 0) {
                                val dailyAvgKwh = String.format(Locale.getDefault(), "%.2f", currentUsage / daysLapsed)
                                val dailyAvgCost = String.format(Locale.getDefault(), "%.2f", billing.totalAmount / daysLapsed)
                                Text(
                                    "Daily Avg: $dailyAvgKwh kWh/d • $dailyAvgCost /d",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (isOrphanGap) {
                                Text(
                                    "Orphan entry (>$ORPHAN_CYCLE_DAYS_THRESHOLD days gap from prior bill) — comparison omitted.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontStyle = FontStyle.Italic
                                )
                            } else {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                                val diffAmount = billing.totalAmount - previousBilling.totalAmount
                                val diffStr = String.format(Locale.getDefault(), "%.2f", Math.abs(diffAmount))
                                val incDecText = if (diffAmount > 0) "Increase of $diffStr" else if (diffAmount < 0) "Decrease of $diffStr" else "No change"
                                val diffColor = if (diffAmount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary

                                val prevUsage = previousBilling.currentKwh - previousBilling.prevKwh
                                val prevRate = if (prevUsage > 0) previousBilling.totalAmount / prevUsage else 0.0
                                val projectedAmount = currentUsage * prevRate

                                val projDiff = billing.totalAmount - projectedAmount
                                val projDiffStr = String.format(Locale.getDefault(), "%.2f", Math.abs(projDiff))

                                val projText = if (projDiff > 0) {
                                    "Actual was $projDiffStr higher than projected"
                                } else if (projDiff < 0) {
                                    "Actual was $projDiffStr lower than projected"
                                } else {
                                    "Actual matched projected amount"
                                }
                                val projColor = if (projDiff > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary

                                Text("Prev vs Current: $incDecText", style = MaterialTheme.typography.bodySmall, color = diffColor, fontWeight = FontWeight.Bold)
                                Text("Proj vs Actual: $projText", style = MaterialTheme.typography.bodySmall, color = projColor, fontWeight = FontWeight.Bold)
                                Text("Projected Amount: ${String.format(Locale.getDefault(), "%.2f", projectedAmount)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        Text(
                            "Insufficient data notes: Requires a prior month's billing record to calculate differences and projections.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontStyle = FontStyle.Italic
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddBillingDialog(
    billingToEdit: Billing?,
    billings: List<Billing>,
    onDismiss: () -> Unit,
    onSave: (Int?, String, Int, Int, Double, Double, Double) -> Unit
) {
    val currentCal = remember { Calendar.getInstance() }
    val currentYear = currentCal.get(Calendar.YEAR)
    val minYear = 1970
    val maxYear = 2100
    val visibleYearCount = 3
    val initialYear = (billingToEdit?.year ?: currentYear).coerceIn(minYear, maxYear)

    var currentStep by remember { mutableStateOf(1) }
    var selectedYear by remember { mutableStateOf(initialYear) }
    var selectedMonth by remember {
        mutableStateOf(billingToEdit?.month ?: BILLING_MONTHS[currentCal.get(Calendar.MONTH)])
    }
    val maxDayInSelectedMonth = daysInCalendarMonth(selectedYear, selectedMonth)
    var selectedDay by remember {
        mutableStateOf(
            clampedReadingDay(
                initialYear,
                billingToEdit?.month ?: BILLING_MONTHS[currentCal.get(Calendar.MONTH)],
                billingToEdit?.readingDay ?: currentCal.get(Calendar.DAY_OF_MONTH)
            )
        )
    }

    var yearWindowStart by remember {
        mutableStateOf((initialYear - 1).coerceIn(minYear, maxYear - visibleYearCount + 1))
    }
    val visibleYears = remember(yearWindowStart) {
        (yearWindowStart until (yearWindowStart + visibleYearCount)).toList()
    }

    var prevKwh by remember {
        mutableStateOf(
            billingToEdit?.prevKwh?.toString()?.let { if (it.endsWith(".0")) it.dropLast(2) else it } ?: ""
        )
    }
    var prevKwhManuallyEdited by remember { mutableStateOf(billingToEdit != null) }
    var currKwh by remember {
        mutableStateOf(
            billingToEdit?.currentKwh?.toString()?.let { if (it.endsWith(".0")) it.dropLast(2) else it } ?: ""
        )
    }
    var totalAmount by remember {
        mutableStateOf(
            billingToEdit?.totalAmount?.toString()?.let { if (it.endsWith(".0")) it.dropLast(2) else it } ?: ""
        )
    }
    var attemptedSubmit by remember { mutableStateOf(false) }

    // Clamp selected day when month/year changes
    LaunchedEffect(selectedMonth, selectedYear) {
        if (selectedDay > maxDayInSelectedMonth) {
            selectedDay = maxDayInSelectedMonth
        }
    }

    // Auto-populate previous reading from the latest active prior bill before the chosen date
    LaunchedEffect(selectedMonth, selectedYear, selectedDay) {
        if (billingToEdit == null && !prevKwhManuallyEdited) {
            val targetKey = selectedYear.toLong() * 12L * 32L +
                monthIndexOf(selectedMonth).toLong() * 32L +
                selectedDay.toLong()
            val prevBilling = billings
                .filter { !it.isVoided && !it.isReversal && billingSortKey(it) < targetKey }
                .maxByOrNull { billingSortKey(it) }
            prevKwh = if (prevBilling != null) {
                val previousValStr = prevBilling.currentKwh.toString()
                if (previousValStr.endsWith(".0")) previousValStr.dropLast(2) else previousValStr
            } else {
                ""
            }
        }
    }

    val prevParsed = prevKwh.toDoubleOrNull()
    val currParsed = currKwh.toDoubleOrNull()
    val totalParsed = totalAmount.toDoubleOrNull()

    val prevError = when {
        prevKwh.isBlank() || prevParsed == null -> "Enter a valid previous reading"
        prevParsed < 0.0 -> "Cannot be negative"
        else -> null
    }
    val currError = when {
        currKwh.isBlank() || currParsed == null -> "Enter a valid current reading"
        currParsed < 0.0 -> "Cannot be negative"
        prevParsed != null && currParsed <= prevParsed -> "Must be greater than previous reading"
        else -> null
    }
    val totalError = when {
        totalAmount.isBlank() || totalParsed == null -> "Enter a valid total amount"
        totalParsed < 0.0 -> "Cannot be negative"
        else -> null
    }
    val isStep2Valid = prevError == null && currError == null && totalError == null

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            if (currentStep == 1) {
                // Step 1: Select Year, Month, and Date (1..28/29/30/31)
                Column(
                    modifier = Modifier
                        .padding(22.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        if (billingToEdit != null) "Edit Billing Date" else "Select Billing Date",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text("Year", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                yearWindowStart = (yearWindowStart - visibleYearCount).coerceAtLeast(minYear)
                            },
                            enabled = yearWindowStart > minYear,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("year_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous years"
                            )
                        }

                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            visibleYears.forEach { year ->
                                val isSelected = year == selectedYear
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        .clickable { selectedYear = year }
                                        .testTag("year_chip_$year"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = year.toString(),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                yearWindowStart = (yearWindowStart + visibleYearCount)
                                    .coerceAtMost(maxYear - visibleYearCount + 1)
                            },
                            enabled = yearWindowStart + visibleYearCount - 1 < maxYear,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("year_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "More years"
                            )
                        }
                    }

                    Text("Month", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BILLING_MONTHS.chunked(4).forEach { rowMonths ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowMonths.forEach { month ->
                                    val isSelected = month == selectedMonth
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable { selectedMonth = month }
                                            .padding(vertical = 8.dp)
                                            .testTag("month_chip_${month.lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            month,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text("Date (1–$maxDayInSelectedMonth)", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..maxDayInSelectedMonth).chunked(7).forEach { weekDays ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                weekDays.forEach { day ->
                                    val isSelected = day == selectedDay
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant
                                            )
                                            .clickable { selectedDay = day }
                                            .testTag("day_chip_$day"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = day.toString(),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                repeat(7 - weekDays.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("cancel_billing_button")
                        ) {
                            Text("Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { currentStep = 2 },
                            modifier = Modifier.testTag("next_billing_step_button")
                        ) {
                            Text("Next")
                        }
                    }
                }
            } else {
                // Step 2: New floating screen for kWh & Amount with top banner showing selected date
                Column(
                    modifier = Modifier
                        .padding(22.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("selected_date_banner"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CalendarToday,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "BILLING DATE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                    )
                                    Text(
                                        text = "$selectedMonth $selectedDay, $selectedYear",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            TextButton(
                                onClick = { currentStep = 1 },
                                modifier = Modifier.testTag("change_date_button")
                            ) {
                                Text("Change")
                            }
                        }
                    }

                    Text(
                        if (billingToEdit != null) "Edit Meter & Amount" else "Enter Meter & Amount",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    OutlinedTextField(
                        value = prevKwh,
                        onValueChange = {
                            prevKwhManuallyEdited = true
                            prevKwh = it
                        },
                        label = { Text("Previous Reading (kWh)") },
                        isError = (attemptedSubmit || prevKwh.isNotEmpty()) && prevError != null,
                        supportingText = if ((attemptedSubmit || prevKwh.isNotEmpty()) && prevError != null) {
                            { Text(prevError) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("prev_kwh_input")
                    )
                    OutlinedTextField(
                        value = currKwh,
                        onValueChange = { currKwh = it },
                        label = { Text("Current Reading (kWh)") },
                        isError = (attemptedSubmit || currKwh.isNotEmpty()) && currError != null,
                        supportingText = if ((attemptedSubmit || currKwh.isNotEmpty()) && currError != null) {
                            { Text(currError) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("curr_kwh_input")
                    )
                    OutlinedTextField(
                        value = totalAmount,
                        onValueChange = { totalAmount = it },
                        label = { Text("Total Amount") },
                        isError = (attemptedSubmit || totalAmount.isNotEmpty()) && totalError != null,
                        supportingText = if ((attemptedSubmit || totalAmount.isNotEmpty()) && totalError != null) {
                            { Text(totalError) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("total_amount_input")
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = { currentStep = 1 },
                            modifier = Modifier.testTag("back_billing_step_button")
                        ) {
                            Text("Back")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                attemptedSubmit = true
                                if (isStep2Valid) {
                                    onSave(
                                        billingToEdit?.id,
                                        selectedMonth,
                                        selectedYear,
                                        selectedDay,
                                        prevParsed!!,
                                        currParsed!!,
                                        totalParsed!!
                                    )
                                }
                            },
                            modifier = Modifier.testTag("save_billing_button")
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}
