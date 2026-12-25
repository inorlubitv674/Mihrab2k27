package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.TasbihPreset
import com.example.data.TasbihState
import com.example.data.UserPreferences
import com.example.domain.QiblaCalculator
import com.example.platform.rememberCompassReading
import com.example.ui.theme.MihrabTheme
import com.example.ui.theme.TabularNumeralStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class CompassTickVector(
    val cos: Float,
    val sin: Float,
    val isCardinal: Boolean,
    val isNorth: Boolean
)

private val COMPASS_TICK_VECTORS: List<CompassTickVector> = (0 until 360 step 15).map { deg ->
    val rad = Math.toRadians(deg.toDouble() - 90.0)
    CompassTickVector(
        cos = cos(rad).toFloat(),
        sin = sin(rad).toFloat(),
        isCardinal = deg % 90 == 0,
        isNorth = deg == 0
    )
}

@Composable
fun ToolsScreen(
    prefs: UserPreferences,
    tasbihState: TasbihState,
    onIncrementTasbih: () -> Unit,
    onSelectPreset: (TasbihPreset) -> Unit,
    onResetTasbih: () -> Unit,
    onAddCustomPreset: (label: String, arabic: String, target: Int) -> Unit
) {
    var activeTool by remember { mutableIntStateOf(0) } // 0 = Qibla, 1 = Tasbih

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
                        text = "Qibla & Dhikr",
                        style = MaterialTheme.typography.labelMedium,
                        color = MihrabTheme.colors.goldText,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Worship Tools",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            item(key = "tool_switcher", contentType = "switcher") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = activeTool == 0,
                        onClick = { activeTool = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("tools_tab_qibla")
                    ) {
                        Text("Qibla Compass")
                    }
                    SegmentedButton(
                        selected = activeTool == 1,
                        onClick = { activeTool = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("tools_tab_tasbih")
                    ) {
                        Text("Digital Tasbih")
                    }
                }
            }

            if (activeTool == 0) {
                item(key = "qibla_panel", contentType = "qibla") {
                    QiblaCompassPanel(prefs = prefs)
                }
            } else {
                item(key = "tasbih_panel", contentType = "tasbih") {
                    DigitalTasbihPanel(
                        tasbihState = tasbihState,
                        onIncrement = onIncrementTasbih,
                        onSelectPreset = onSelectPreset,
                        onReset = onResetTasbih,
                        onAddCustomPreset = onAddCustomPreset
                    )
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun QiblaCompassPanel(prefs: UserPreferences) {
    val locale = LocalLocale.current.platformLocale
    val compass by rememberCompassReading(prefs.latitude, prefs.longitude)
    val qiblaBearing = remember(prefs.latitude, prefs.longitude) {
        QiblaCalculator.calculateBearing(prefs.latitude, prefs.longitude)
    }
    val distanceKm = remember(prefs.latitude, prefs.longitude) {
        QiblaCalculator.calculateDistanceKm(prefs.latitude, prefs.longitude)
    }
    val deltaDeg = QiblaCalculator.shortestAngleDiff(compass.trueHeadingDeg, qiblaBearing)
    val aligned = compass.sensorsAvailable && QiblaCalculator.isAligned(compass.trueHeadingDeg, qiblaBearing)

    val haptic = LocalHapticFeedback.current
    var wasAligned by remember { mutableStateOf(false) }
    LaunchedEffect(aligned) {
        if (aligned && !wasAligned) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        wasAligned = aligned
    }

    val ringColor by animateColorAsState(
        targetValue = if (aligned) MihrabTheme.colors.goldDecorative else MaterialTheme.colorScheme.primary,
        label = "qibla_ring_color"
    )
    val dialRotation by animateFloatAsState(
        targetValue = (-compass.trueHeadingDeg).toFloat(),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 200f),
        label = "qibla_dial_rotation"
    )
    val arrowRotation = qiblaBearing.toFloat()
    val borderColor = MihrabTheme.colors.cardBorder
    val goldColor = MihrabTheme.colors.goldDecorative
    val northColor = MihrabTheme.colors.missed
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!compass.sensorsAvailable) {
            Surface(
                color = MihrabTheme.colors.lateBg,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Explore, contentDescription = null, tint = MihrabTheme.colors.late)
                    Text(
                        text = "Magnetometer unavailable on this device. True Qibla bearing from ${prefs.cityLabel} is ${qiblaBearing.roundToInt()}° from true north.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MihrabTheme.colors.late
                    )
                }
            }
        } else if (compass.needsCalibration) {
            Surface(
                color = MihrabTheme.colors.lateBg,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MihrabTheme.colors.late)
                    Text(
                        text = "Compass accuracy is low. Slowly move your phone in a figure-8 pattern away from metal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MihrabTheme.colors.late
                    )
                }
            }
        }

        // Rotating Compass Dial Canvas
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(1f)
                .semantics {
                    contentDescription = "Qibla compass dial pointing toward Makkah. Heading ${compass.trueHeadingDeg.roundToInt()} degrees true north, Qibla at ${qiblaBearing.roundToInt()} degrees."
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val radius = size.minDimension / 2f - 10.dp.toPx()
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val tipY = center.y - radius * 0.74f
                        val arrowPath = Path().apply {
                            moveTo(center.x, tipY)
                            lineTo(center.x - 12.dp.toPx(), tipY + 26.dp.toPx())
                            lineTo(center.x, tipY + 19.dp.toPx())
                            lineTo(center.x + 12.dp.toPx(), tipY + 26.dp.toPx())
                            close()
                        }
                        val tickStrokeCardinal = 2.5.dp.toPx()
                        val tickStrokeMinor = 1.2.dp.toPx()
                        val outerStroke = Stroke(width = 4.dp.toPx())
                        val normalStroke = Stroke(width = 2.dp.toPx())
                        val innerStroke = Stroke(width = 1.dp.toPx())
                        val haloRadius = radius + 8.dp.toPx()
                        val indexTop = Offset(center.x, center.y - radius - 8.dp.toPx())
                        val indexBottom = Offset(center.x, center.y - radius + 12.dp.toPx())
                        val arrowBase = Offset(center.x, tipY + 19.dp.toPx())
                        val indexStrokeWidth = 3.dp.toPx()
                        val shaftStrokeWidth = 3.5.dp.toPx()
                        val centerDotRadius = 7.dp.toPx()
                        val ticks = COMPASS_TICK_VECTORS.map { tick ->
                            val inner = radius * if (tick.isCardinal) 0.80f else 0.88f
                            val outer = radius * 0.96f
                            Triple(
                                Offset(center.x + inner * tick.cos, center.y + inner * tick.sin),
                                Offset(center.x + outer * tick.cos, center.y + outer * tick.sin),
                                tick
                            )
                        }

                        onDrawBehind {
                            if (aligned) {
                                drawCircle(
                                    color = goldColor.copy(alpha = 0.2f),
                                    radius = haloRadius,
                                    center = center
                                )
                            }

                            drawCircle(color = surfaceColor, radius = radius, center = center)
                            drawCircle(
                                color = ringColor,
                                radius = radius,
                                center = center,
                                style = if (aligned) outerStroke else normalStroke
                            )
                            drawCircle(
                                color = borderColor,
                                radius = radius * 0.78f,
                                center = center,
                                style = innerStroke
                            )

                            drawLine(
                                color = if (aligned) goldColor else onSurfaceColor,
                                start = indexTop,
                                end = indexBottom,
                                strokeWidth = indexStrokeWidth,
                                cap = StrokeCap.Round
                            )

                            rotate(degrees = dialRotation, pivot = center) {
                                for ((start, end, tick) in ticks) {
                                    drawLine(
                                        color = when {
                                            tick.isNorth -> northColor
                                            tick.isCardinal -> onSurfaceColor.copy(alpha = 0.75f)
                                            else -> borderColor
                                        },
                                        start = start,
                                        end = end,
                                        strokeWidth = if (tick.isCardinal) tickStrokeCardinal else tickStrokeMinor,
                                        cap = StrokeCap.Round
                                    )
                                }

                                rotate(degrees = arrowRotation, pivot = center) {
                                    drawLine(
                                        color = ringColor,
                                        start = center,
                                        end = arrowBase,
                                        strokeWidth = shaftStrokeWidth,
                                        cap = StrokeCap.Round
                                    )
                                    drawPath(path = arrowPath, color = goldColor)
                                    drawCircle(
                                        color = if (aligned) goldColor else ringColor,
                                        radius = centerDotRadius,
                                        center = center
                                    )
                                }
                            }
                        }
                    }
            )
        }

        // Alignment Readout Pill
        Surface(
            color = if (aligned) MihrabTheme.colors.goldBg else MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(50),
            border = BorderStroke(
                1.dp,
                if (aligned) MihrabTheme.colors.goldDecorative else MihrabTheme.colors.cardBorder
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (aligned) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MihrabTheme.colors.goldText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = when {
                        aligned -> "Aligned with Qibla"
                        abs(deltaDeg) < 1.0 -> "Facing Qibla"
                        deltaDeg > 0 -> "Turn ${deltaDeg.roundToInt()}° right"
                        else -> "Turn ${abs(deltaDeg).roundToInt()}° left"
                    },
                    style = TabularNumeralStyle.copy(
                        fontSize = MaterialTheme.typography.labelLarge.fontSize,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = if (aligned) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Bearing & Declination Metadata Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CompassStat("Qibla", "${qiblaBearing.roundToInt()}°")
                CompassStat("Distance", String.format(locale, "%,.0f km", distanceKm))
                CompassStat(
                    "Declination",
                    String.format(locale, "%+.1f°", compass.declinationDeg)
                )
            }
        }
    }
}

@Composable
private fun CompassStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = TabularNumeralStyle.copy(
                fontSize = MaterialTheme.typography.titleMedium.fontSize,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DigitalTasbihPanel(
    tasbihState: TasbihState,
    onIncrement: () -> Unit,
    onSelectPreset: (TasbihPreset) -> Unit,
    onReset: () -> Unit,
    onAddCustomPreset: (label: String, arabic: String, target: Int) -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 450f),
        label = "tasbih_pulse"
    )
    val progress by animateFloatAsState(
        targetValue = (tasbihState.currentCount.toFloat() / tasbihState.targetCount.coerceAtLeast(1)).coerceIn(0f, 1f),
        animationSpec = spring(),
        label = "tasbih_ring_progress"
    )

    var showResetConfirm by remember { mutableStateOf(false) }
    var showAddPresetDialog by remember { mutableStateOf(false) }
    val activePreset = tasbihState.activePreset
    val ringColor = MaterialTheme.colorScheme.primary
    val goldColor = MihrabTheme.colors.goldDecorative
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Horizontal Preset Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tasbihState.allPresets.forEach { preset ->
                FilterChip(
                    selected = preset.id == activePreset.id,
                    onClick = { onSelectPreset(preset) },
                    label = { Text("${preset.label} · ${preset.target}") },
                    modifier = Modifier.testTag("tasbih_preset_${preset.id}")
                )
            }
            OutlinedButton(
                onClick = { showAddPresetDialog = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("tasbih_add_preset_button")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add custom dhikr", modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Custom")
            }
        }

        // Active Dhikr Heading
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (activePreset.arabic.isNotBlank()) {
                Text(
                    text = activePreset.arabic,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
            }
            Text(
                text = activePreset.label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Large Tactile Tap Ring
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(252.dp)
                .scale(scale)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(bounded = true)
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onIncrement()
                }
                .semantics {
                    contentDescription = "Tap to count ${activePreset.label}. Current count ${tasbihState.currentCount} of ${tasbihState.targetCount}."
                }
                .testTag("tasbih_tap_button")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 10.dp.toPx()
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    color = if (progress >= 0.99f) goldColor else ringColor,
                    startAngle = -90f,
                    sweepAngle = progress * 360f,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
                modifier = Modifier.size(214.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = tasbihState.currentCount.toString(),
                        style = TabularNumeralStyle.copy(
                            fontSize = MaterialTheme.typography.displayLarge.fontSize * 1.35f,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "of ${tasbihState.targetCount}",
                        style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap anywhere",
                        style = MaterialTheme.typography.labelSmall,
                        color = MihrabTheme.colors.goldText
                    )
                }
            }
        }

        // Rounds / Lifetime / Reset Row
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompassStat("Rounds", tasbihState.roundsCompleted.toString())
                CompassStat("Lifetime", String.format(locale, "%,d", tasbihState.lifetimeTotal))
                OutlinedButton(
                    onClick = { showResetConfirm = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("tasbih_reset_button")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Reset")
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset active counter?") },
            text = { Text("This clears the current count and rounds. Your lifetime synced total stays preserved.") },
            confirmButton = {
                Button(
                    onClick = {
                        onReset()
                        showResetConfirm = false
                    },
                    modifier = Modifier.testTag("tasbih_reset_confirm")
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showAddPresetDialog) {
        AddCustomDhikrDialog(
            onDismiss = { showAddPresetDialog = false },
            onAdd = { label, arabic, target ->
                onAddCustomPreset(label, arabic, target)
                showAddPresetDialog = false
            }
        )
    }
}

@Composable
private fun AddCustomDhikrDialog(
    onDismiss: () -> Unit,
    onAdd: (label: String, arabic: String, target: Int) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var arabic by remember { mutableStateOf("") }
    var targetText by remember { mutableStateOf("33") }
    val valid = label.isNotBlank() && (targetText.toIntOrNull() ?: 0) in 1..10_000

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom Dhikr") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(40) },
                    label = { Text("Phrase / Name") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = arabic,
                    onValueChange = { arabic = it.take(60) },
                    label = { Text("Arabic (optional)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Target count (1–10000)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(label, arabic, targetText.toIntOrNull() ?: 33) },
                enabled = valid
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
