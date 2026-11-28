package com.example

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.Billing
import com.example.data.billingSortKey
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

private enum class AnalysisRange(val label: String, val limit: Int?) {
    THREE_MONTHS("3M", 3),
    SIX_MONTHS("6M", 6),
    ONE_YEAR("1Y", 12),
    ALL("All", null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisScreen(modifier: Modifier = Modifier, viewModel: BillingViewModel) {
    val billings by viewModel.allBillings.collectAsStateWithLifecycle()
    var selectedRange by remember { mutableStateOf(AnalysisRange.SIX_MONTHS) }

    // Exclude voided and reversal audit entries, then sort chronologically
    val allActiveBillings = remember(billings) {
        billings
            .filter { !it.isVoided && !it.isReversal }
            .sortedBy { billingSortKey(it) }
    }

    val sortedBillings = remember(allActiveBillings, selectedRange) {
        selectedRange.limit?.let { allActiveBillings.takeLast(it) } ?: allActiveBillings
    }

    if (allActiveBillings.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp),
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
                        imageVector = Icons.Filled.Analytics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    "Historical Analysis",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "Not enough data to perform analysis. Please add billing records.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "Historical Analysis",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnalysisRange.entries.forEach { range ->
                    FilterChip(
                        selected = selectedRange == range,
                        onClick = { selectedRange = range },
                        label = { Text(range.label) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("analysis_range_${range.name.lowercase(Locale.ROOT)}")
                    )
                }
            }

            val rangeAvgAmount = sortedBillings.map { it.totalAmount }.average().toFloat()
            val allTimeAvgAmount = allActiveBillings.map { it.totalAmount }.average().toFloat()
            val rangeAvgKwh = sortedBillings.map { it.currentKwh - it.prevKwh }.average().toFloat()
            val allTimeAvgKwh = allActiveBillings.map { it.currentKwh - it.prevKwh }.average().toFloat()

            val rawMaxAmount = max(
                sortedBillings.maxOfOrNull { it.totalAmount }?.toFloat() ?: 0f,
                allTimeAvgAmount
            )
            val maxAmount = if (rawMaxAmount <= 0f) 100f else rawMaxAmount
            val rawMaxKwh = max(
                sortedBillings.maxOfOrNull { it.currentKwh - it.prevKwh }?.toFloat() ?: 0f,
                allTimeAvgKwh
            )
            val maxKwh = if (rawMaxKwh <= 0f) 100f else rawMaxKwh

            // 1. Amount Chart
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(228.dp)
                    .testTag("analysis_amount_chart"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Bill Amount", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(10.dp))

                    val barColor = MaterialTheme.colorScheme.primary
                    val rangeAvgColor = MaterialTheme.colorScheme.error
                    val allTimeAvgColor = MaterialTheme.colorScheme.tertiary
                    val gridColor = MaterialTheme.colorScheme.outlineVariant

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                String.format(Locale.getDefault(), "%.0f", maxAmount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val canvasWidth = size.width
                            val canvasHeight = size.height

                            listOf(0.25f, 0.5f, 0.75f).forEach { ratio ->
                                val gridY = canvasHeight * ratio
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, gridY),
                                    end = Offset(canvasWidth, gridY),
                                    strokeWidth = 1.5f
                                )
                            }

                            val barWidth = canvasWidth / (max(sortedBillings.size, 1) * 2f)
                            val space = barWidth

                            sortedBillings.forEachIndexed { index, bill ->
                                val amount = bill.totalAmount.toFloat()
                                val barHeight = (amount / maxAmount) * canvasHeight
                                val x = (index * (barWidth + space)) + (space / 2)
                                val y = canvasHeight - barHeight

                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(barColor, barColor.copy(alpha = 0.72f)),
                                        startY = y,
                                        endY = canvasHeight
                                    ),
                                    topLeft = Offset(x, y),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                            }

                            val allTimeY = canvasHeight - ((allTimeAvgAmount / maxAmount) * canvasHeight)
                            drawLine(
                                color = allTimeAvgColor.copy(alpha = 0.85f),
                                start = Offset(0f, allTimeY),
                                end = Offset(canvasWidth, allTimeY),
                                strokeWidth = 3.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f)
                            )

                            val rangeY = canvasHeight - ((rangeAvgAmount / maxAmount) * canvasHeight)
                            drawLine(
                                color = rangeAvgColor.copy(alpha = 0.8f),
                                start = Offset(0f, rangeY),
                                end = Offset(canvasWidth, rangeY),
                                strokeWidth = 3.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    ChartXAxisLabels(sortedBillings, leadingPadDp = 34)
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                        Text("Actual", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.width(14.dp).height(3.dp).background(MaterialTheme.colorScheme.error))
                        Text("${selectedRange.label} Avg", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                        Text("All-Time Avg", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // 2. Usage (kWh) Chart
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(228.dp)
                    .testTag("analysis_usage_chart"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Power Usage (kWh)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(10.dp))

                    val barColor = MaterialTheme.colorScheme.secondary
                    val rangeAvgColor = MaterialTheme.colorScheme.error
                    val allTimeAvgColor = MaterialTheme.colorScheme.tertiary
                    val gridColor = MaterialTheme.colorScheme.outlineVariant

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                String.format(Locale.getDefault(), "%.0f", maxKwh),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val canvasWidth = size.width
                            val canvasHeight = size.height

                            listOf(0.25f, 0.5f, 0.75f).forEach { ratio ->
                                val gridY = canvasHeight * ratio
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, gridY),
                                    end = Offset(canvasWidth, gridY),
                                    strokeWidth = 1.5f
                                )
                            }

                            val barWidth = canvasWidth / (max(sortedBillings.size, 1) * 2f)
                            val space = barWidth

                            sortedBillings.forEachIndexed { index, bill ->
                                val consumed = (bill.currentKwh - bill.prevKwh).toFloat()
                                val barHeight = (consumed / maxKwh) * canvasHeight
                                val x = (index * (barWidth + space)) + (space / 2)
                                val y = canvasHeight - barHeight

                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(barColor, barColor.copy(alpha = 0.72f)),
                                        startY = y,
                                        endY = canvasHeight
                                    ),
                                    topLeft = Offset(x, y),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                            }

                            val allTimeY = canvasHeight - ((allTimeAvgKwh / maxKwh) * canvasHeight)
                            drawLine(
                                color = allTimeAvgColor.copy(alpha = 0.85f),
                                start = Offset(0f, allTimeY),
                                end = Offset(canvasWidth, allTimeY),
                                strokeWidth = 3.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f)
                            )

                            val rangeY = canvasHeight - ((rangeAvgKwh / maxKwh) * canvasHeight)
                            drawLine(
                                color = rangeAvgColor.copy(alpha = 0.8f),
                                start = Offset(0f, rangeY),
                                end = Offset(canvasWidth, rangeY),
                                strokeWidth = 3.5f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    ChartXAxisLabels(sortedBillings, leadingPadDp = 34)
                }
            }

            // 3. Rate Line Chart
            val rawMaxRate = sortedBillings.maxOfOrNull { if (it.currentKwh > it.prevKwh) it.totalAmount / (it.currentKwh - it.prevKwh) else 0.0 }?.toFloat() ?: 1f
            val maxRate = if (rawMaxRate <= 0f) 1f else rawMaxRate * 1.2f

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(215.dp)
                    .testTag("analysis_rate_chart"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text("Rate History", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(10.dp))

                    val lineColor = MaterialTheme.colorScheme.tertiary
                    val dotCenterColor = MaterialTheme.colorScheme.surface
                    val gridColor = MaterialTheme.colorScheme.outlineVariant

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                String.format(Locale.getDefault(), "%.2f", maxRate),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "0.00",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val canvasWidth = size.width
                            val canvasHeight = size.height
                            val stepX = if (sortedBillings.size > 1) canvasWidth / (sortedBillings.size - 1).toFloat() else canvasWidth
                            val usableHeight = canvasHeight - 20f

                            listOf(0.25f, 0.5f, 0.75f).forEach { ratio ->
                                val gridY = canvasHeight * ratio
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, gridY),
                                    end = Offset(canvasWidth, gridY),
                                    strokeWidth = 1.5f
                                )
                            }

                            val path = Path()
                            val fillPath = Path()
                            val points = mutableListOf<Offset>()

                            sortedBillings.forEachIndexed { index, bill ->
                                val consumed = bill.currentKwh - bill.prevKwh
                                val rate = if (consumed > 0) (bill.totalAmount / consumed).toFloat() else 0f

                                val x = if (sortedBillings.size == 1) canvasWidth / 2f else index * stepX
                                val y = 10f + usableHeight - ((rate / maxRate) * usableHeight)

                                points.add(Offset(x, y))

                                if (index == 0) {
                                    path.moveTo(x, y)
                                    fillPath.moveTo(x, canvasHeight)
                                    fillPath.lineTo(x, y)
                                } else {
                                    path.lineTo(x, y)
                                    fillPath.lineTo(x, y)
                                }
                            }

                            if (points.size > 1) {
                                fillPath.lineTo(points.last().x, canvasHeight)
                                fillPath.close()

                                drawPath(
                                    path = fillPath,
                                    brush = Brush.verticalGradient(
                                        colors = listOf(lineColor.copy(alpha = 0.22f), Color.Transparent)
                                    )
                                )
                                drawPath(
                                    path = path,
                                    color = lineColor,
                                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                            points.forEach { point ->
                                drawCircle(color = lineColor, radius = 9f, center = point)
                                drawCircle(color = dotCenterColor, radius = 4.5f, center = point)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    ChartXAxisLabels(sortedBillings, leadingPadDp = 34)
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("analysis_insights_card"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Insights,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text("Insights", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }

                    if (sortedBillings.size < 2) {
                        Text(
                            "• Add at least 2 active bills to compare month-over-month trends and averages.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        val lastBill = sortedBillings.last()

                        val rangeDiff = lastBill.totalAmount - rangeAvgAmount
                        val rangeDiffStr = String.format(Locale.getDefault(), "%.2f", Math.abs(rangeDiff))
                        if (rangeDiff > 0) {
                            Text(
                                "• Your last bill was higher than your ${selectedRange.label} average by $rangeDiffStr.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            Text(
                                "• Your last bill was below your ${selectedRange.label} average by $rangeDiffStr.",
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        val allTimeDiff = lastBill.totalAmount - allTimeAvgAmount
                        val allTimeDiffStr = String.format(Locale.getDefault(), "%.2f", Math.abs(allTimeDiff))
                        if (allTimeDiff > 0) {
                            Text(
                                "• Your last bill was higher than your all-time average by $allTimeDiffStr.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            Text(
                                "• Your last bill was below your all-time average by $allTimeDiffStr.",
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        val current = sortedBillings[sortedBillings.size - 1]
                        val prev = sortedBillings[sortedBillings.size - 2]
                        val currentKwh = current.currentKwh - current.prevKwh
                        val prevKwh = prev.currentKwh - prev.prevKwh

                        val kwhDiff = currentKwh - prevKwh
                        val kwhDiffStr = String.format(Locale.getDefault(), "%.1f", Math.abs(kwhDiff))
                        if (kwhDiff > 0) {
                            Text("• Usage increased by $kwhDiffStr kWh from the previous month.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text("• Usage decreased by $kwhDiffStr kWh from the previous month.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartXAxisLabels(billings: List<Billing>, leadingPadDp: Int) {
    val displayedIndices = remember(billings) {
        if (billings.size <= 6) {
            billings.indices.toList()
        } else {
            val maxLabels = 5
            val step = ceil((billings.size - 1) / (maxLabels - 1).toFloat()).toInt().coerceAtLeast(1)
            val indices = mutableListOf<Int>()
            var idx = 0
            while (idx < billings.lastIndex) {
                if (billings.lastIndex - idx >= max(1, step / 2)) {
                    indices.add(idx)
                }
                idx += step
            }
            if (indices.lastOrNull() != billings.lastIndex) {
                indices.add(billings.lastIndex)
            }
            indices
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = leadingPadDp.dp),
        horizontalArrangement = if (displayedIndices.size == 1) Arrangement.Center else Arrangement.SpaceBetween
    ) {
        displayedIndices.forEach { index ->
            val bill = billings[index]
            val shortYear = String.format(Locale.getDefault(), "%02d", bill.year % 100)
            Text(
                text = "${bill.month} '$shortYear",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
