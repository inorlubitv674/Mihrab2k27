package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.PlannerUiState
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.QazaLedger
import com.example.data.UserPreferences
import com.example.domain.HeatmapDay
import com.example.domain.PrayerTimeCalculator
import com.example.domain.StreakCalculator
import com.example.domain.StreakMetrics
import com.example.ui.theme.MihrabTheme
import com.example.ui.theme.TabularNumeralStyle
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreaksQazaScreen(
    prefs: UserPreferences,
    metrics: StreakMetrics,
    logsByDate: Map<String, PrayerLog>,
    qazaLedger: QazaLedger,
    plannerState: PlannerUiState,
    onToggleAutoTrackQaza: (Boolean) -> Unit,
    onAdjustQaza: (Prayer, delta: Int, countAsMadeUp: Boolean) -> Unit,
    onSetBacklog: (Map<Prayer, Int>) -> Unit,
    onGeneratePlan: (dailyMinutes: Int) -> Unit,
    onClearPlanner: () -> Unit
) {

    var showEstimatorDialog by remember { mutableStateOf(false) }
    var showPlannerSheet by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header", contentType = "header") {
                Column {
                    Text(
                        text = "Consistency & Makeup",
                        style = MaterialTheme.typography.labelMedium,
                        color = MihrabTheme.colors.goldText,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Streaks & Qaza",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // KPI Summary Row
            item(key = "kpis", contentType = "kpis") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricCard(
                        title = "Current",
                        value = "${metrics.currentStreak}d",
                        subtitle = "5/5 days",
                        highlight = true,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        title = "Best Run",
                        value = "${metrics.bestStreak}d",
                        subtitle = "all time",
                        highlight = false,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        title = "30 Days",
                        value = "${(metrics.completionRate30Days * 100).toInt()}%",
                        subtitle = "${metrics.completedLast30Days}/150",
                        highlight = false,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 28-Day Emerald Heatmap
            item(key = "heatmap", contentType = "heatmap") {
                val heatmapRows = remember(metrics.heatmapDays) { metrics.heatmapDays.chunked(7) }
                val primaryColor = MaterialTheme.colorScheme.primary
                val emptyCellColor = MaterialTheme.colorScheme.surfaceVariant
                val heatmapPalette = remember(primaryColor, emptyCellColor) {
                    listOf(
                        emptyCellColor,
                        primaryColor.copy(alpha = 0.16f),
                        primaryColor.copy(alpha = 0.30f),
                        primaryColor.copy(alpha = 0.50f),
                        primaryColor.copy(alpha = 0.75f),
                        primaryColor
                    )
                }
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Last 4 Weeks",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "0–5 prayers/day",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            heatmapRows.forEach { week ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    week.forEach { day ->
                                        HeatmapCell(
                                            day = day,
                                            cellColor = heatmapPalette[day.completedCount.coerceIn(0, 5)],
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Less",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            listOf(0, 2, 4, 5).forEach { level ->
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 2.dp)
                                        .size(12.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(heatmapColor(level))
                                )
                            }
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "5/5",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Qaza Ledger Header Card
            item(key = "qaza_ledger", contentType = "qaza_ledger") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Qaza Ledger",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${qazaLedger.totalRemaining} remaining · ${qazaLedger.totalMadeUp} made up",
                                    style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = { showEstimatorDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("qaza_estimator_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Calculate,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Estimate")
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Auto-track missed prayers",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Daily prayers marked Missed update this ledger automatically",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = prefs.autoTrackQaza,
                                    onCheckedChange = onToggleAutoTrackQaza,
                                    modifier = Modifier.testTag("auto_track_qaza_switch")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Prayer.entries.forEachIndexed { index, prayer ->
                            val count = qazaLedger.countFor(prayer)
                            QazaCounterRow(
                                prayer = prayer,
                                remaining = count,
                                onAddOne = { onAdjustQaza(prayer, 1, false) },
                                onMakeUpOne = { onAdjustQaza(prayer, -1, true) }
                            )
                            if (index < Prayer.entries.lastIndex) {
                                HorizontalDivider(
                                    color = MihrabTheme.colors.cardBorder.copy(alpha = 0.6f),
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Opt-in Deep-Reasoning Qaza Planner Entry with Privacy Note
                        OutlinedButton(
                            onClick = { showPlannerSheet = true },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("plan_my_qaza_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = "Plan My Qaza Schedule",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Sends your Qaza counts and 30-day summary to Gemini to build your schedule.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showEstimatorDialog) {
        QazaEstimatorDialog(
            onDismiss = { showEstimatorDialog = false },
            onApply = { counts ->
                onSetBacklog(counts)
                showEstimatorDialog = false
            }
        )
    }

    if (showPlannerSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                showPlannerSheet = false
                onClearPlanner()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            QazaPlannerSheetContent(
                totalRemaining = qazaLedger.totalRemaining,
                plannerState = plannerState,
                onGenerate = onGeneratePlan,
                onClose = {
                    showPlannerSheet = false
                    onClearPlanner()
                }
            )
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = if (highlight) null else BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (highlight) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = MihrabTheme.colors.goldDecorative,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (highlight) MihrabTheme.colors.heroMuted else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.headlineSmall.fontSize,
                    fontWeight = FontWeight.Bold
                ),
                color = if (highlight) MihrabTheme.colors.heroOnText else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlight) MihrabTheme.colors.heroMuted else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HeatmapCell(
    day: HeatmapDay,
    cellColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(cellColor)
    ) {
        Text(
            text = day.date.dayOfMonth.toString(),
            style = TabularNumeralStyle.copy(
                fontSize = MaterialTheme.typography.labelSmall.fontSize,
                fontWeight = if (day.isToday) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (day.completedCount >= 4) {
                MihrabTheme.colors.heroOnText
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            }
        )
    }
}

@Composable
private fun heatmapColor(completedCount: Int) = when (completedCount) {
    5 -> MaterialTheme.colorScheme.primary
    4 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
    2 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
    1 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    else -> MaterialTheme.colorScheme.surfaceVariant
}

@Composable
private fun QazaCounterRow(
    prayer: Prayer,
    remaining: Int,
    onAddOne: () -> Unit,
    onMakeUpOne: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = prayer.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = prayer.arabicName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (remaining == 0) "All caught up" else "$remaining to make up",
                style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                color = if (remaining == 0) MihrabTheme.colors.onTime else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onAddOne,
                modifier = Modifier.testTag("qaza_add_${prayer.key}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add missed ${prayer.displayName}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = remaining.toString(),
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.titleMedium.fontSize,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 34.dp)
            )
            IconButton(
                onClick = onMakeUpOne,
                enabled = remaining > 0,
                modifier = Modifier.testTag("qaza_makeup_${prayer.key}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Mark one ${prayer.displayName} Qaza made up",
                    tint = if (remaining > 0) MihrabTheme.colors.onTime else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun QazaEstimatorDialog(
    onDismiss: () -> Unit,
    onApply: (Map<Prayer, Int>) -> Unit
) {
    var yearsText by remember { mutableStateOf("0") }
    var monthsText by remember { mutableStateOf("1") }
    var daysText by remember { mutableStateOf("0") }

    val years = yearsText.toIntOrNull()?.coerceIn(0, 80) ?: 0
    val months = monthsText.toIntOrNull()?.coerceIn(0, 11) ?: 0
    val days = daysText.toIntOrNull()?.coerceIn(0, 30) ?: 0
    val estimatedDays = (years * 365 + months * 30 + days).coerceIn(0, 50_000)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Set Starting Backlog",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Estimate missed duration to seed each of the five daily prayers equally. You can fine-tune individual prayers afterward.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = yearsText,
                        onValueChange = { yearsText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Years") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = monthsText,
                        onValueChange = { monthsText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Months") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = daysText,
                        onValueChange = { daysText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Days") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Sets $estimatedDays per prayer (${estimatedDays * 5} total).",
                    style = TabularNumeralStyle.copy(
                        fontSize = MaterialTheme.typography.labelMedium.fontSize,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(Prayer.entries.associateWith { estimatedDays }) },
                modifier = Modifier.testTag("qaza_estimator_apply")
            ) {
                Text("Apply Backlog")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun QazaPlannerSheetContent(
    totalRemaining: Int,
    plannerState: PlannerUiState,
    onGenerate: (dailyMinutes: Int) -> Unit,
    onClose: () -> Unit
) {
    var dailyMinutes by remember { mutableFloatStateOf(20f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Personalized Qaza Plan",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Uses deep reasoning to pace your $totalRemaining remaining prayers gently alongside your recent consistency. Your counts and 30-day summary are sent to Gemini.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Daily extra time for Qaza",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = "${dailyMinutes.toInt()} min/day",
                    style = TabularNumeralStyle.copy(
                        fontSize = MaterialTheme.typography.labelLarge.fontSize,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = dailyMinutes,
                onValueChange = { dailyMinutes = it },
                valueRange = 10f..60f,
                steps = 4
            )
        }

        when (plannerState) {
            is PlannerUiState.Idle -> {
                Button(
                    onClick = { onGenerate(dailyMinutes.toInt()) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("generate_qaza_plan_button")
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Generate Schedule")
                }
            }
            is PlannerUiState.Loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.size(12.dp))
                    Text(
                        text = "Thinking through your best schedule…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            is PlannerUiState.Streaming -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = plannerState.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            is PlannerUiState.Success -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = plannerState.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onGenerate(dailyMinutes.toInt()) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Regenerate")
                    }
                    Button(
                        onClick = onClose,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Done")
                    }
                }
            }
            is PlannerUiState.Error -> {
                Surface(
                    color = MihrabTheme.colors.missedBg,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = plannerState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MihrabTheme.colors.missed,
                        modifier = Modifier.padding(14.dp)
                    )
                }
                Button(
                    onClick = { onGenerate(dailyMinutes.toInt()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Retry")
                }
            }
        }
    }
}
