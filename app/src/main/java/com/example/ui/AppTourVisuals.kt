package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.MihrabTheme
import com.example.ui.theme.TabularNumeralStyle

@Composable
internal fun TourStepVisual(stepIndex: Int) {
    val gold = MihrabTheme.colors.goldDecorative
    Surface(
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, gold.copy(alpha = 0.4f)),
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(MihrabTheme.colors.heroStart, MihrabTheme.colors.heroEnd)
                    )
                )
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            when (stepIndex) {
                0 -> WelcomeVisual()
                1 -> TodayDateStripVisual()
                2 -> StreaksHeatmapVisual()
                3 -> QazaLedgerVisual()
                4 -> ToolsCompassTasbihVisual()
                5 -> RemindersSoundVisual()
                else -> WidgetsCloudVisual()
            }
        }
    }
}

@Composable
private fun WelcomeVisual() {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_auth_arch)
    } else {
        null
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AsyncImage(
            model = R.drawable.img_auth_arch,
            contentDescription = "Mihrab sanctuary arch",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 76.dp, height = 96.dp)
                .clip(RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp, bottomStart = 12.dp, bottomEnd = 12.dp))
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "محراب  ·  Mihrab",
                style = MaterialTheme.typography.titleLarge,
                color = MihrabTheme.colors.heroOnText
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniTabChip(Icons.Outlined.WbSunny, "Today")
                MiniTabChip(Icons.Outlined.BarChart, "Streaks")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniTabChip(Icons.Outlined.Explore, "Tools")
                MiniTabChip(Icons.Outlined.Settings, "Settings")
            }
        }
    }
}

@Composable
private fun MiniTabChip(icon: ImageVector, label: String) {
    Surface(
        color = Color.White.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(0.75.dp, MihrabTheme.colors.goldDecorative.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MihrabTheme.colors.goldDecorative, modifier = Modifier.size(13.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroOnText)
        }
    }
}

@Composable
private fun TodayDateStripVisual() {
    val gold = MihrabTheme.colors.goldDecorative
    val sampleDays = listOf("Tue" to "22", "Wed" to "23", "Thu" to "24", "Fri" to "25", "Sat" to "26", "Sun" to "27", "Mon" to "28")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("NEXT PRAYER", style = MaterialTheme.typography.labelSmall, color = gold)
                Text("Asr  العصر", style = MaterialTheme.typography.titleLarge, color = MihrabTheme.colors.heroOnText)
            }
            Surface(color = Color.White.copy(alpha = 0.15f), shape = RoundedCornerShape(50)) {
                Text(
                    "3/5 done",
                    style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                    color = MihrabTheme.colors.heroOnText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            sampleDays.forEachIndexed { idx, (dow, dom) ->
                val isCenter = idx == 3
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCenter) gold.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                    border = BorderStroke(if (isCenter) 2.dp else 0.75.dp, if (isCenter) gold else Color.White.copy(alpha = 0.2f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        Text(dow, style = MaterialTheme.typography.labelSmall, color = if (isCenter) gold else MihrabTheme.colors.heroMuted, maxLines = 1)
                        Text(dom, style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize, fontWeight = FontWeight.Bold), color = MihrabTheme.colors.heroOnText)
                    }
                }
            }
        }
        Text(
            "Today stays centered · Selected day glows in gold",
            style = MaterialTheme.typography.labelSmall,
            color = MihrabTheme.colors.heroMuted
        )
    }
}

@Composable
private fun StreaksHeatmapVisual() {
    val gold = MihrabTheme.colors.goldDecorative
    val pattern = listOf(
        5, 4, 5, 5, 3, 5, 5,
        5, 5, 4, 5, 5, 5, 4,
        2, 5, 5, 5, 5, 4, 5,
        5, 5, 5, 5, 5, 5, 4
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StatMiniBadge("Current", "6d")
            StatMiniBadge("Best", "14d")
            StatMiniBadge("30-Day", "91%")
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            pattern.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    week.forEach { count ->
                        val alpha = when {
                            count >= 5 -> 1f
                            count >= 3 -> 0.55f
                            else -> 0.22f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (count >= 5) gold.copy(alpha = 0.85f) else Color(0xFF6EC4A7).copy(alpha = alpha))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatMiniBadge(label: String, value: String) {
    Surface(
        color = Color.White.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.Bold), color = MihrabTheme.colors.heroOnText)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroMuted)
        }
    }
}

@Composable
private fun QazaLedgerVisual() {
    val gold = MihrabTheme.colors.goldDecorative
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(color = Color(0x33E78D86), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0x99E78D86))) {
                Text("Missed  →  +1 Qaza", style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroOnText, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
            Surface(color = Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp)) {
                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, tint = gold, modifier = Modifier.size(14.dp))
                    Text("Undo anytime", style = MaterialTheme.typography.labelSmall, color = gold)
                }
            }
        }
        Surface(
            color = Color.White.copy(alpha = 0.12f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, gold.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = gold, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Plan My Qaza", style = MaterialTheme.typography.labelLarge, color = MihrabTheme.colors.heroOnText)
                    Text("Optional smart makeup schedule based on your pace", style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroMuted)
                }
            }
        }
    }
}

@Composable
private fun ToolsCompassTasbihVisual() {
    val gold = MihrabTheme.colors.goldDecorative
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp)) {
                Canvas(modifier = Modifier.size(72.dp)) {
                    drawCircle(color = Color.White.copy(alpha = 0.22f), style = Stroke(width = 3.dp.toPx()))
                    drawCircle(color = gold, radius = size.minDimension / 2f - 4.dp.toPx(), style = Stroke(width = 1.5.dp.toPx()))
                }
                Icon(Icons.Rounded.Navigation, contentDescription = null, tint = gold, modifier = Modifier.size(26.dp))
            }
            Text("Qibla · ±5° Lock", style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroOnText)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp)) {
                Canvas(modifier = Modifier.size(72.dp)) {
                    drawArc(color = Color.White.copy(alpha = 0.22f), startAngle = 0f, sweepAngle = 360f, useCenter = false, style = Stroke(width = 5.dp.toPx()))
                    drawArc(color = gold, startAngle = -90f, sweepAngle = 240f, useCenter = false, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
                }
                Text("22", style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Bold), color = MihrabTheme.colors.heroOnText)
            }
            Text("Tasbih · 22 / 33", style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroOnText)
        }
    }
}

@Composable
private fun RemindersSoundVisual() {
    val gold = MihrabTheme.colors.goldDecorative
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("MWL", "ISNA", "Makkah", "Karachi").forEach { m ->
                Surface(
                    color = if (m == "Makkah") gold.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.8.dp, if (m == "Makkah") gold else Color.White.copy(alpha = 0.2f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                        Text(m, style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroOnText, maxLines = 1)
                    }
                }
            }
        }
        Surface(
            color = Color.White.copy(alpha = 0.12f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = gold, modifier = Modifier.size(18.dp))
                Text("Custom prayer alert tone · Preview · Silent", style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroOnText, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = gold, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun WidgetsCloudVisual() {
    val gold = MihrabTheme.colors.goldDecorative
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Surface(
            color = Color.White.copy(alpha = 0.14f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, gold.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Widgets, contentDescription = null, tint = gold, modifier = Modifier.size(20.dp))
                    Column {
                        Text("Mihrab Next Prayer", style = MaterialTheme.typography.labelLarge, color = MihrabTheme.colors.heroOnText)
                        Text("Asr · 03:45 PM · in 1h 12m", style = MaterialTheme.typography.labelSmall, color = MihrabTheme.colors.heroMuted)
                    }
                }
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF6EC4A7), modifier = Modifier.size(18.dp))
            }
        }
        Surface(
            color = Color.White.copy(alpha = 0.10f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(22.dp).padding(horizontal = 10.dp, vertical = 6.dp)) {
                val cellW = (size.width - 16.dp.toPx()) / 5f
                repeat(5) { i ->
                    drawRoundRect(
                        color = if (i == 2) gold.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.25f),
                        topLeft = Offset(i * (cellW + 4.dp.toPx()), 0f),
                        size = Size(cellW, size.height),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(0.dp))
        Text(
            "Both widgets resize smoothly & sync offline",
            style = MaterialTheme.typography.labelSmall,
            color = MihrabTheme.colors.heroMuted
        )
    }
}
