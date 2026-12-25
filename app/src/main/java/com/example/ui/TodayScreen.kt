package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Shield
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

@Composable
fun TodayScreen(
    prefs: UserPreferences,
    logsByDate: Map<String, PrayerLog>,
    currentStreak: Int,
    isLoading: Boolean,
    errorMessage: String?,
    onSetStatus: (dateKey: String, prayer: Prayer, status: PrayerStatus) -> Unit,
    onToggleJamaah: (dateKey: String, prayer: Prayer, isJamaah: Boolean) -> Unit,
    onSetDayExcused: (dateKey: String, excused: Boolean) -> Unit,
    onSetPrayerNote: (dateKey: String, prayer: Prayer, note: String) -> Unit,
    onToggleReminder: (prayer: Prayer, enabled: Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    val zoneId = remember(prefs.timezoneId) { PrayerTimeCalculator.resolveZoneId(prefs.timezoneId) }
    var now by remember { mutableStateOf(Instant.now()) }
    val today = remember(now.atZone(zoneId).toLocalDate()) { now.atZone(zoneId).toLocalDate() }
    val nextPrayer = remember(now.epochSecond / 60, prefs) {
        PrayerTimeCalculator.nextPrayer(now, prefs)
    }

    // Only wake up at the next prayer trigger or once per minute for date rollover;
    // the live countdown ticks inside a tiny leaf Text composable inside HeroPrayerCard.
    LaunchedEffect(nextPrayer.triggerAt) {
        val msUntilTrigger = nextPrayer.triggerAt.toEpochMilli() - System.currentTimeMillis()
        delay(msUntilTrigger.coerceIn(1_000L, 60_000L))
        now = Instant.now()
    }

    var selectedDate by remember(today) { mutableStateOf(today) }
    val selectedDateKey = remember(selectedDate) { StreakCalculator.formatDateKey(selectedDate) }
    val schedule = remember(selectedDate, prefs) {
        PrayerTimeCalculator.calculate(selectedDate, prefs)
    }
    val formattedTimes = remember(schedule, zoneId) {
        Prayer.entries.associateWith { prayer ->
            PrayerTimeCalculator.formatLocalTime(schedule.timeFor(prayer), zoneId)
        }
    }
    val sunriseLabel = remember(schedule, zoneId) {
        PrayerTimeCalculator.formatLocalTime(schedule.sunrise, zoneId)
    }
    val nextTimeLabel = remember(nextPrayer, zoneId) {
        PrayerTimeCalculator.formatLocalTime(nextPrayer.triggerAt, zoneId)
    }
    val weekDates = remember(today) { (-3..3).map { today.plusDays(it.toLong()) } }
    val weekDayCounts = remember(weekDates, logsByDate) {
        weekDates.associateWith { day ->
            val dayKey = StreakCalculator.formatDateKey(day)
            logsByDate[dayKey]?.let { PrayerLog.computeCompletedCount(it.statuses) } ?: 0
        }
    }

    val activeLog = remember(logsByDate, selectedDateKey, prefs.userId) {
        logsByDate[selectedDateKey] ?: PrayerLog.emptyFor(prefs.userId, selectedDateKey)
    }
    val completedCount = remember(activeLog.statuses) {
        PrayerLog.computeCompletedCount(activeLog.statuses)
    }
    var notePrayer by remember { mutableStateOf<Prayer?>(null) }

    val locale = LocalLocale.current.platformLocale
    val dateFormatter = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM", locale) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Editorial Greeting & Hijri Header
            item(key = "header", contentType = "header") {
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
                                text = "${currentStreak}d",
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
            item(key = "hero_card", contentType = "hero") {
                HeroPrayerCard(
                    nextPrayer = nextPrayer.prayer,
                    nextTimeLabel = nextTimeLabel,
                    nextTriggerAt = nextPrayer.triggerAt,
                    isTomorrow = nextPrayer.isTomorrow,
                    cityLabel = prefs.cityLabel,
                    locationMode = prefs.locationMode,
                    methodLabel = prefs.calculationMethod.shortLabel,
                    sunriseLabel = sunriseLabel,
                    completedCount = completedCount,
                    onLocationClick = onOpenSettings
                )
            }

            if (errorMessage != null) {
                item(key = "error_banner", contentType = "error") {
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
            item(key = "date_strip", contentType = "date_strip") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    weekDates.forEach { day ->
                        val dayKey = StreakCalculator.formatDateKey(day)
                        val dayExcused = logsByDate[dayKey]?.excused == true
                        DayChip(
                            date = day,
                            completedCount = weekDayCounts[day] ?: 0,
                            isExcused = dayExcused,
                            isSelected = day == selectedDate,
                            isToday = day == today,
                            isFuture = day.isAfter(today),
                            onClick = { if (!day.isAfter(today)) selectedDate = day },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Excused / Travel Streak Protection Toggle
            item(key = "excused_toggle", contentType = "excused_toggle") {
                Surface(
                    onClick = { onSetDayExcused(selectedDateKey, !activeLog.excused) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (activeLog.excused) MihrabTheme.colors.goldBg else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (activeLog.excused) MihrabTheme.colors.goldDecorative else MihrabTheme.colors.cardBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("excused_day_toggle")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                tint = if (activeLog.excused) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (activeLog.excused) {
                                    "Excused day · Streak protected"
                                } else {
                                    "Mark day as excused / travel"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (activeLog.excused) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = if (activeLog.excused) "On" else "Off",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (activeLog.excused) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Section Header
            item(key = "section_header", contentType = "section_header") {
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
                            text = if (activeLog.excused) "Excused" else "$completedCount / 5 complete",
                            style = TabularNumeralStyle.copy(
                                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (activeLog.excused) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 5 Daily Prayer Rows
            items(Prayer.entries, key = { it.key }, contentType = { "prayer_card" }) { prayer ->
                val status = activeLog.statusOf(prayer)
                val isJamaah = activeLog.isJamaah(prayer)
                val note = activeLog.noteFor(prayer)
                val isNext = selectedDate == today && nextPrayer.prayer == prayer && !nextPrayer.isTomorrow
                val timeLabel = formattedTimes[prayer].orEmpty()
                PrayerLogCard(
                    prayer = prayer,
                    timeLabel = timeLabel,
                    status = status,
                    isJamaah = isJamaah,
                    note = note,
                    isNextUpcoming = isNext,
                    reminderOn = prefs.remindersEnabled && prefs.isReminderOn(prayer),
                    onSelectStatus = { chosen ->
                        val target = if (chosen == status) PrayerStatus.UNLOGGED else chosen
                        onSetStatus(selectedDateKey, prayer, target)
                    },
                    onToggleJamaah = { onToggleJamaah(selectedDateKey, prayer, !isJamaah) },
                    onEditNote = { notePrayer = prayer },
                    onToggleReminder = { onToggleReminder(prayer, !prefs.isReminderOn(prayer)) }
                )
            }

            item(key = "bottom_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    val activeNotePrayer = notePrayer
    if (activeNotePrayer != null) {
        PrayerNoteDialog(
            prayer = activeNotePrayer,
            dateLabel = selectedDate.format(dateFormatter),
            initialNote = activeLog.noteFor(activeNotePrayer),
            onDismiss = { notePrayer = null },
            onSave = { updated ->
                onSetPrayerNote(selectedDateKey, activeNotePrayer, updated)
                notePrayer = null
            }
        )
    }
}

@Composable
private fun HeroPrayerCard(
    nextPrayer: Prayer,
    nextTimeLabel: String,
    nextTriggerAt: Instant,
    isTomorrow: Boolean,
    cityLabel: String,
    locationMode: LocationMode,
    methodLabel: String,
    sunriseLabel: String,
    completedCount: Int,
    onLocationClick: () -> Unit
) {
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
            Image(
                painter = painterResource(R.drawable.img_hero_pattern),
                contentDescription = null,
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
                            PrayerCountdownText(
                                targetInstant = nextTriggerAt,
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
private fun PrayerCountdownText(
    targetInstant: Instant,
    color: Color
) {
    var display by remember(targetInstant) {
        mutableStateOf(PrayerTimeCalculator.formatCountdown(Instant.now(), targetInstant))
    }
    LaunchedEffect(targetInstant) {
        while (true) {
            delay(30_000L)
            display = PrayerTimeCalculator.formatCountdown(Instant.now(), targetInstant)
        }
    }
    Text(
        text = "•  in $display",
        style = TabularNumeralStyle.copy(
            fontSize = MaterialTheme.typography.bodyMedium.fontSize
        ),
        color = color
    )
}

@Composable
private fun DayChip(
    date: LocalDate,
    completedCount: Int,
    isExcused: Boolean,
    isSelected: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val locale = LocalLocale.current.platformLocale
    val bgColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isExcused -> MihrabTheme.colors.goldBg
        isToday -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.surface
    }
    val contentColor = when {
        isSelected -> MaterialTheme.colorScheme.onPrimary
        isExcused -> MihrabTheme.colors.goldText
        isToday -> MaterialTheme.colorScheme.onPrimaryContainer
        isFuture -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val dotColor = when {
        isExcused -> MihrabTheme.colors.goldDecorative
        completedCount == 5 -> if (isSelected) MihrabTheme.colors.goldDecorative else MihrabTheme.colors.onTime
        completedCount > 0 -> if (isSelected) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        isToday && !isSelected -> MaterialTheme.colorScheme.primary
        else -> Color.Transparent
    }

    val goldGlow = MihrabTheme.colors.goldDecorative
    // Cached static layered gold aura — keeps the glowing selected outline
    // without triggering a 60fps infinite redraw loop while scrolling.
    val glowModifier = if (isSelected) {
        Modifier.drawWithCache {
            val baseRadius = 16.dp.toPx()
            val layers = listOf(
                Triple(6.dp.toPx(), goldGlow.copy(alpha = 0.16f), Stroke(width = 5.4.dp.toPx())),
                Triple(3.5.dp.toPx(), goldGlow.copy(alpha = 0.30f), Stroke(width = 3.15.dp.toPx())),
                Triple(1.5.dp.toPx(), goldGlow.copy(alpha = 0.56f), Stroke(width = 1.6.dp.toPx()))
            ).map { (spread, color, stroke) ->
                Triple(
                    Offset(-spread, -spread),
                    Size(size.width + spread * 2f, size.height + spread * 2f),
                    CornerRadius(baseRadius + spread, baseRadius + spread)
                ) to (color to stroke)
            }
            onDrawBehind {
                for ((rect, style) in layers) {
                    drawRoundRect(
                        color = style.first,
                        topLeft = rect.first,
                        size = rect.second,
                        cornerRadius = rect.third,
                        style = style.second
                    )
                }
            }
        }
    } else {
        Modifier
    }

    Surface(
        onClick = onClick,
        enabled = !isFuture,
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(
            width = when {
                isSelected -> 2.dp
                isToday -> 1.5.dp
                else -> 1.dp
            },
            color = when {
                isSelected -> goldGlow
                isToday -> MaterialTheme.colorScheme.primary
                else -> MihrabTheme.colors.cardBorder
            }
        ),
        modifier = modifier
            .then(glowModifier)
            .semantics {
                contentDescription = buildString {
                    if (isToday) append("Today, ")
                    append(date.dayOfWeek.getDisplayName(TextStyle.FULL, locale))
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
                text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).take(3),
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
    note: String,
    isNextUpcoming: Boolean,
    reminderOn: Boolean,
    onSelectStatus: (PrayerStatus) -> Unit,
    onToggleJamaah: () -> Unit,
    onEditNote: () -> Unit,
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

                // Note, Jama'ah & Reminder Controls (minimum 48dp touch targets)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEditNote,
                        modifier = Modifier.testTag("note_toggle_${prayer.key}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EditNote,
                            contentDescription = if (note.isNotBlank()) "Edit ${prayer.displayName} reflection note" else "Add ${prayer.displayName} reflection note",
                            tint = if (note.isNotBlank()) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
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

            if (note.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = MihrabTheme.colors.goldBg.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    onClick = onEditNote,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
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
