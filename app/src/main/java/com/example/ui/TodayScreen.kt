package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.LocationMode
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import com.example.data.UserPreferences
import com.example.domain.PrayerTimeCalculator
import com.example.domain.StreakCalculator
import com.example.ui.theme.MihrabTheme
import com.example.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun TodayScreen(
    prefs: UserPreferences,
    logsByDate: Map<String, PrayerLog>,
    isLoading: Boolean,
    errorMessage: String?,
    onSetStatus: (dateKey: String, prayer: Prayer, status: PrayerStatus) -> Unit,
    onToggleJamaah: (dateKey: String, prayer: Prayer, isJamaah: Boolean) -> Unit,
    onToggleReminder: (prayer: Prayer, enabled: Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    val zoneId = remember(prefs.timezoneId) { PrayerTimeCalculator.resolveZoneId(prefs.timezoneId) }
    // The countdown only needs minute-level precision, so tick every 15s
    // instead of every second. The old 1s ticker recomposed the whole
    // LazyColumn 60x/minute and competed with taps on the main thread.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            now = Instant.now()
        }
    }

    val today = remember(now, zoneId) { now.atZone(zoneId).toLocalDate() }
    var selectedDate by remember(today) { mutableStateOf(today) }
    val selectedDateKey = remember(selectedDate) { StreakCalculator.formatDateKey(selectedDate) }
    val schedule = remember(selectedDate, prefs) {
        PrayerTimeCalculator.calculate(selectedDate, prefs)
    }
    val nextPrayer = remember(now.epochSecond / 15, prefs) {
        PrayerTimeCalculator.nextPrayer(now, prefs)
    }
    val streakMetrics = remember(logsByDate, today) {
        StreakCalculator.calculate(logsByDate, today)
    }
    val activeLog = logsByDate[selectedDateKey] ?: PrayerLog.emptyFor(prefs.userId, selectedDateKey)
    val completedCount = PrayerLog.computeCompletedCount(activeLog.statuses)

    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Editorial Greeting & Hijri Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = schedule.hijri.formatted(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MihrabTheme.colors.goldText,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = selectedDate.format(dateFormatter),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Surface(
                        color = MihrabTheme.colors.goldBg,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, MihrabTheme.colors.goldDecorative.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalFireDepartment,
                                contentDescription = "Current streak",
                                tint = MihrabTheme.colors.goldText,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${streakMetrics.currentStreak}d",
                                style = TabularNumeralStyle.copy(
                                    fontSize = MaterialTheme.typography.labelLarge.fontSize,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MihrabTheme.colors.goldText
                            )
                        }
                    }
                }
            }

            // Hero Next Prayer Emerald Card
            item {
                HeroPrayerCard(
                    nextPrayer = nextPrayer.prayer,
                    nextTimeLabel = PrayerTimeCalculator.formatLocalTime(nextPrayer.triggerAt, zoneId),
                    countdownLabel = PrayerTimeCalculator.formatCountdown(now, nextPrayer.triggerAt),
                    isTomorrow = nextPrayer.isTomorrow,
                    cityLabel = prefs.cityLabel,
                    locationMode = prefs.locationMode,
                    methodLabel = prefs.calculationMethod.shortLabel,
                    sunriseLabel = PrayerTimeCalculator.formatLocalTime(schedule.sunrise, zoneId),
                    completedCount = completedCount,
                    onLocationClick = onOpenSettings
                )
            }

            if (errorMessage != null) {
                item {
                    Surface(
                        color = MihrabTheme.colors.missedBg,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MihrabTheme.colors.missed,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // 7-Day Date Strip (always centered on today)
            item {
                val weekDates = remember(today) { (-3..3).map { today.plusDays(it.toLong()) } }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    weekDates.forEach { day ->
                        val isSelected = day == selectedDate
                        val dayKey = StreakCalculator.formatDateKey(day)
                        val dayDone = logsByDate[dayKey]?.let { PrayerLog.computeCompletedCount(it.statuses) } ?: 0
                        DayChip(
                            date = day,
                            completedCount = dayDone,
                            isSelected = isSelected,
                            isToday = day == today,
                            isFuture = day.isAfter(today),
                            onClick = { selectedDate = day },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedDate == today) "Today's Prayers" else "Logged Prayers",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = "$completedCount / 5 complete",
                            style = TabularNumeralStyle.copy(
                                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 5 Daily Prayer Rows
            items(Prayer.entries, key = { it.key }) { prayer ->
                val status = activeLog.statusOf(prayer)
                val isJamaah = activeLog.isJamaah(prayer)
                val isNext = selectedDate == today && nextPrayer.prayer == prayer && !nextPrayer.isTomorrow
                val timeLabel = PrayerTimeCalculator.formatLocalTime(schedule.timeFor(prayer), zoneId)
                PrayerLogCard(
                    prayer = prayer,
                    timeLabel = timeLabel,
                    status = status,
                    isJamaah = isJamaah,
                    isNextUpcoming = isNext,
                    reminderOn = prefs.remindersEnabled && prefs.isReminderOn(prayer),
                    onSelectStatus = { chosen ->
                        val target = if (chosen == status) PrayerStatus.UNLOGGED else chosen
                        onSetStatus(selectedDateKey, prayer, target)
                    },
                    onToggleJamaah = { onToggleJamaah(selectedDateKey, prayer, !isJamaah) },
                    onToggleReminder = { onToggleReminder(prayer, !prefs.isReminderOn(prayer)) }
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun HeroPrayerCard(
    nextPrayer: Prayer,
    nextTimeLabel: String,
    countdownLabel: String,
    isTomorrow: Boolean,
    cityLabel: String,
    locationMode: LocationMode,
    methodLabel: String,
    sunriseLabel: String,
    completedCount: Int,
    onLocationClick: () -> Unit
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_pattern)
    } else {
        null
    }
    val progress by animateFloatAsState(
        targetValue = (completedCount / 5f).coerceIn(0f, 1f),
        animationSpec = spring(),
        label = "daily_progress_sweep"
    )
    val goldColor = MihrabTheme.colors.goldDecorative
    val trackColor = Color.White.copy(alpha = 0.22f)

    Surface(
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, goldColor.copy(alpha = 0.35f)),
        shadowElevation = 4.dp,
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
        ) {
            AsyncImage(
                model = R.drawable.img_hero_pattern,
                contentDescription = null,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                alpha = 0.42f,
                modifier = Modifier.matchParentSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onLocationClick,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("hero_location_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocationOn,
                                contentDescription = "Change location",
                                tint = goldColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "$cityLabel · ${if (locationMode == LocationMode.GPS) "GPS" else methodLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MihrabTheme.colors.heroOnText
                            )
                        }
                    }

                    Text(
                        text = "Sunrise $sunriseLabel",
                        style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                        color = MihrabTheme.colors.heroMuted
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isTomorrow) "Next Prayer · Tomorrow" else "Next Prayer",
                            style = MaterialTheme.typography.labelMedium,
                            color = MihrabTheme.colors.heroMuted
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = nextPrayer.displayName,
                                style = MaterialTheme.typography.displayMedium,
                                color = MihrabTheme.colors.heroOnText
                            )
                            Text(
                                text = nextPrayer.arabicName,
                                style = MaterialTheme.typography.titleLarge,
                                color = goldColor,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = nextTimeLabel,
                                style = TabularNumeralStyle.copy(
                                    fontSize = MaterialTheme.typography.titleMedium.fontSize,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MihrabTheme.colors.heroOnText
                            )
                            Text(
                                text = "•  in $countdownLabel",
                                style = TabularNumeralStyle.copy(
                                    fontSize = MaterialTheme.typography.bodyMedium.fontSize
                                ),
                                color = MihrabTheme.colors.heroMuted
                            )
                        }
                    }

                    // Daily completion ring
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(68.dp)
                            .semantics {
                                contentDescription = "$completedCount of 5 prayers completed today"
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = goldColor,
                                startAngle = -90f,
                                sweepAngle = progress * 360f,
                                useCenter = false,
                                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$completedCount/5",
                                style = TabularNumeralStyle.copy(
                                    fontSize = MaterialTheme.typography.titleSmall.fontSize,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MihrabTheme.colors.heroOnText
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayChip(
    date: LocalDate,
    completedCount: Int,
    isSelected: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.primary
            isToday -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.surface
        },
        label = "day_chip_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.onPrimary
            isToday -> MaterialTheme.colorScheme.onPrimaryContainer
            isFuture -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.onSurface
        },
        label = "day_chip_fg"
    )
    val dotColor = when {
        completedCount == 5 -> if (isSelected) MihrabTheme.colors.goldDecorative else MihrabTheme.colors.onTime
        completedCount > 0 -> if (isSelected) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        isToday && !isSelected -> MaterialTheme.colorScheme.primary
        else -> Color.Transparent
    }

    val goldGlow = MihrabTheme.colors.goldDecorative
    val glowPulse = if (isSelected) {
        val transition = rememberInfiniteTransition(label = "selected_date_glow")
        val alpha by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.92f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "selected_date_glow_alpha"
        )
        alpha
    } else {
        0f
    }

    val glowModifier = if (isSelected) {
        Modifier.drawBehind {
            val baseRadius = 16.dp.toPx()
            // Soft outer radiant glow rings
            listOf(
                6.dp.toPx() to 0.16f,
                3.5.dp.toPx() to 0.30f,
                1.5.dp.toPx() to 0.52f
            ).forEach { (spread, alphaFactor) ->
                drawRoundRect(
                    color = goldGlow.copy(alpha = alphaFactor * glowPulse),
                    topLeft = Offset(-spread, -spread),
                    size = Size(size.width + spread * 2f, size.height + spread * 2f),
                    cornerRadius = CornerRadius(baseRadius + spread, baseRadius + spread),
                    style = Stroke(width = (spread * 0.9f).coerceAtLeast(1.5.dp.toPx()))
                )
            }
        }
    } else {
        Modifier
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(
            width = when {
                isSelected -> 2.dp
                isToday -> 1.5.dp
                else -> 1.dp
            },
            color = when {
                isSelected -> goldGlow.copy(alpha = (0.72f + 0.28f * glowPulse).coerceIn(0f, 1f))
                isToday -> MaterialTheme.colorScheme.primary
                else -> MihrabTheme.colors.cardBorder
            }
        ),
        shadowElevation = if (isSelected) 6.dp else 0.dp,
        modifier = modifier
            .then(glowModifier)
            .semantics {
                contentDescription = buildString {
                    if (isToday) append("Today, ")
                    append(date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()))
                    append(" ")
                    append(date.dayOfMonth)
                    append(", ")
                    append(completedCount)
                    append(" of 5 prayers complete")
                }
            }
            .testTag(if (isToday) "day_chip_today" else "day_chip_${date.dayOfMonth}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                color = contentColor.copy(alpha = if (isSelected || isToday) 0.95f else 0.72f),
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = date.dayOfMonth.toString(),
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.titleMedium.fontSize,
                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = contentColor
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
    }
}

@Composable
private fun PrayerLogCard(
    prayer: Prayer,
    timeLabel: String,
    status: PrayerStatus,
    isJamaah: Boolean,
    isNextUpcoming: Boolean,
    reminderOn: Boolean,
    onSelectStatus: (PrayerStatus) -> Unit,
    onToggleJamaah: () -> Unit,
    onToggleReminder: () -> Unit
) {
    val borderColor = when {
        status == PrayerStatus.ON_TIME -> MihrabTheme.colors.onTime.copy(alpha = 0.4f)
        status == PrayerStatus.MISSED -> MihrabTheme.colors.missed.copy(alpha = 0.4f)
        isNextUpcoming -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        else -> MihrabTheme.colors.cardBorder
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (isNextUpcoming) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("prayer_card_${prayer.key}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val iconTint = when (status) {
                        PrayerStatus.ON_TIME -> MihrabTheme.colors.onTime
                        PrayerStatus.LATE -> MihrabTheme.colors.late
                        PrayerStatus.MISSED -> MihrabTheme.colors.missed
                        PrayerStatus.UNLOGGED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    }
                    val statusIcon = when (status) {
                        PrayerStatus.ON_TIME -> Icons.Rounded.CheckCircle
                        PrayerStatus.LATE -> Icons.Rounded.Schedule
                        PrayerStatus.MISSED -> Icons.Rounded.Close
                        PrayerStatus.UNLOGGED -> Icons.Rounded.RadioButtonUnchecked
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                when (status) {
                                    PrayerStatus.ON_TIME -> MihrabTheme.colors.onTimeBg
                                    PrayerStatus.LATE -> MihrabTheme.colors.lateBg
                                    PrayerStatus.MISSED -> MihrabTheme.colors.missedBg
                                    PrayerStatus.UNLOGGED -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = status.label,
                            tint = iconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Column {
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
                            text = timeLabel,
                            style = TabularNumeralStyle.copy(
                                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Jama'ah & Reminder Controls (minimum 48dp touch targets)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleJamaah,
                        modifier = Modifier.testTag("jamaah_toggle_${prayer.key}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Group,
                            contentDescription = if (isJamaah) "Prayed in Jama'ah" else "Mark as Jama'ah",
                            tint = if (isJamaah) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleReminder,
                        modifier = Modifier.testTag("reminder_toggle_${prayer.key}")
                    ) {
                        Icon(
                            imageVector = if (reminderOn) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                            contentDescription = if (reminderOn) "Disable ${prayer.displayName} reminder" else "Enable ${prayer.displayName} reminder",
                            tint = if (reminderOn) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick status selector pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusActionPill(
                    label = "On Time",
                    selected = status == PrayerStatus.ON_TIME,
                    selectedBg = MihrabTheme.colors.onTimeBg,
                    selectedFg = MihrabTheme.colors.onTime,
                    onClick = { onSelectStatus(PrayerStatus.ON_TIME) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("status_${prayer.key}_on_time")
                )
                StatusActionPill(
                    label = "Late",
                    selected = status == PrayerStatus.LATE,
                    selectedBg = MihrabTheme.colors.lateBg,
                    selectedFg = MihrabTheme.colors.late,
                    onClick = { onSelectStatus(PrayerStatus.LATE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("status_${prayer.key}_late")
                )
                StatusActionPill(
                    label = "Missed",
                    selected = status == PrayerStatus.MISSED,
                    selectedBg = MihrabTheme.colors.missedBg,
                    selectedFg = MihrabTheme.colors.missed,
                    onClick = { onSelectStatus(PrayerStatus.MISSED) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("status_${prayer.key}_missed")
                )
            }
        }
    }
}

@Composable
private fun StatusActionPill(
    label: String,
    selected: Boolean,
    selectedBg: Color,
    selectedFg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) selectedBg else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        label = "pill_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) selectedFg else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "pill_fg"
    )
    // Surface gives an immediate ripple (press feedback in the same frame as the
    // touch) and proper button semantics, instead of a bare clickable Box that
    // looked dead until the server round-trip finished.
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bg,
        contentColor = fg,
        modifier = modifier
            .height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fg
            )
        }
    }
}
