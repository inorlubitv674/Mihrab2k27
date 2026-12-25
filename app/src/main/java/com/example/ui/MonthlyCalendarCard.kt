package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import com.example.domain.StreakCalculator
import com.example.ui.theme.MihrabTheme
import com.example.ui.theme.TabularNumeralStyle
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyCalendarCard(
    today: LocalDate,
    logsByDate: Map<String, PrayerLog>,
    userId: String,
    onSetStatus: (dateKey: String, prayer: Prayer, status: PrayerStatus) -> Unit,
    onToggleJamaah: (dateKey: String, prayer: Prayer, isJamaah: Boolean) -> Unit,
    onSetDayExcused: (dateKey: String, excused: Boolean) -> Unit,
    onSetPrayerNote: (dateKey: String, prayer: Prayer, note: String) -> Unit
) {
    val currentMonth = remember(today) { YearMonth.from(today) }
    var displayedMonth by remember(currentMonth) { mutableStateOf(currentMonth) }
    var editingDate by remember { mutableStateOf<LocalDate?>(null) }

    val locale = LocalLocale.current.platformLocale
    val monthFormatter = remember(locale) { DateTimeFormatter.ofPattern("MMMM yyyy", locale) }
    val dayHeaderLabels = remember { listOf("M", "T", "W", "T", "F", "S", "S") }

    val primaryColor = MaterialTheme.colorScheme.primary
    val emptyCellColor = MaterialTheme.colorScheme.surfaceVariant
    val goldBg = MihrabTheme.colors.goldBg
    val goldBorder = MihrabTheme.colors.goldDecorative
    val palette = remember(primaryColor, emptyCellColor) {
        listOf(
            emptyCellColor,
            primaryColor.copy(alpha = 0.16f),
            primaryColor.copy(alpha = 0.30f),
            primaryColor.copy(alpha = 0.50f),
            primaryColor.copy(alpha = 0.75f),
            primaryColor
        )
    }

    // Build Monday-first 7-column weeks for displayedMonth
    val weeks = remember(displayedMonth) {
        val firstDay = displayedMonth.atDay(1)
        val leadingBlanks = (firstDay.dayOfWeek.value - 1) // Monday = 1 -> 0 blanks
        val totalDays = displayedMonth.lengthOfMonth()
        val slots = buildList<LocalDate?> {
            repeat(leadingBlanks) { add(null) }
            for (day in 1..totalDays) add(displayedMonth.atDay(day))
            while (size % 7 != 0) add(null)
        }
        slots.chunked(7)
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
                IconButton(
                    onClick = { displayedMonth = displayedMonth.minusMonths(1) },
                    modifier = Modifier.testTag("calendar_prev_month")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Previous month"
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = displayedMonth.format(monthFormatter),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap any day to edit",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        if (displayedMonth.isBefore(currentMonth)) {
                            displayedMonth = displayedMonth.plusMonths(1)
                        }
                    },
                    enabled = displayedMonth.isBefore(currentMonth),
                    modifier = Modifier.testTag("calendar_next_month")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Next month"
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Weekday Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                dayHeaderLabels.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                weeks.forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        week.forEach { date ->
                            if (date == null) {
                                Spacer(modifier = Modifier.weight(1f))
                            } else {
                                val dateKey = StreakCalculator.formatDateKey(date)
                                val log = logsByDate[dateKey]
                                val completed = log?.let { PrayerLog.computeCompletedCount(it.statuses) } ?: 0
                                val isExcused = log?.excused == true
                                val isToday = date == today
                                val isFuture = date.isAfter(today)
                                val hasNotes = log?.notes?.values?.any { it.isNotBlank() } == true

                                CalendarDayCell(
                                    date = date,
                                    completedCount = completed,
                                    isExcused = isExcused,
                                    isToday = isToday,
                                    isFuture = isFuture,
                                    hasNotes = hasNotes,
                                    bgColor = when {
                                        isExcused -> goldBg
                                        else -> palette[completed.coerceIn(0, 5)]
                                    },
                                    borderColor = when {
                                        isToday -> MihrabTheme.colors.goldDecorative
                                        isExcused -> goldBorder.copy(alpha = 0.65f)
                                        else -> Color.Transparent
                                    },
                                    onClick = { if (!isFuture) editingDate = date },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Legend Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(goldBg)
                            .border(1.dp, goldBorder.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                    )
                    Text(
                        text = "Excused",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                                .background(palette[level])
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

    val activeDate = editingDate
    if (activeDate != null) {
        val activeKey = StreakCalculator.formatDateKey(activeDate)
        val activeLog = logsByDate[activeKey] ?: PrayerLog.emptyFor(userId, activeKey)
        ModalBottomSheet(
            onDismissRequest = { editingDate = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CalendarDayEditorSheet(
                date = activeDate,
                log = activeLog,
                onSetStatus = { prayer, status ->
                    onSetStatus(activeKey, prayer, status)
                },
                onToggleJamaah = { prayer, isJamaah ->
                    onToggleJamaah(activeKey, prayer, isJamaah)
                },
                onSetExcused = { excused ->
                    onSetDayExcused(activeKey, excused)
                },
                onSetNote = { prayer, note ->
                    onSetPrayerNote(activeKey, prayer, note)
                }
            )
        }
    }
}

@Composable
private fun CalendarDayCell(
    date: LocalDate,
    completedCount: Int,
    isExcused: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    hasNotes: Boolean,
    bgColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val locale = LocalLocale.current.platformLocale
    val textColor = when {
        isExcused -> MihrabTheme.colors.goldText
        completedCount >= 4 -> MihrabTheme.colors.heroOnText
        isFuture -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.30f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFuture) bgColor.copy(alpha = 0.45f) else bgColor)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(if (isToday) 2.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                }
            )
            .clickable(enabled = !isFuture, onClick = onClick)
            .semantics {
                contentDescription = buildString {
                    append(date.dayOfWeek.getDisplayName(TextStyle.FULL, locale))
                    append(" ")
                    append(date.dayOfMonth)
                    if (isExcused) {
                        append(", excused day")
                    } else {
                        append(", $completedCount of 5 prayers complete")
                    }
                    if (hasNotes) append(", has reflection note")
                }
            }
            .testTag("calendar_day_${StreakCalculator.formatDateKey(date)}")
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = date.dayOfMonth.toString(),
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.labelMedium.fontSize,
                    fontWeight = if (isToday || isExcused) FontWeight.Bold else FontWeight.Medium
                ),
                color = textColor
            )
            if (isExcused || hasNotes) {
                Spacer(modifier = Modifier.height(1.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (completedCount >= 4 && !isExcused) MihrabTheme.colors.goldDecorative
                            else MihrabTheme.colors.goldText
                        )
                )
            }
        }
    }
}

@Composable
private fun CalendarDayEditorSheet(
    date: LocalDate,
    log: PrayerLog,
    onSetStatus: (Prayer, PrayerStatus) -> Unit,
    onToggleJamaah: (Prayer, Boolean) -> Unit,
    onSetExcused: (Boolean) -> Unit,
    onSetNote: (Prayer, String) -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale) }
    val dateLabel = remember(date, formatter) { date.format(formatter) }
    val completed = remember(log.statuses) { PrayerLog.computeCompletedCount(log.statuses) }
    var notePrayer by remember { mutableStateOf<Prayer?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column {
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (log.excused) "Excused · Streak protected" else "$completed / 5 prayers complete",
                style = MaterialTheme.typography.bodySmall,
                color = if (log.excused) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Excused / Travel Protection Toggle
        Surface(
            color = if (log.excused) MihrabTheme.colors.goldBg else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                1.dp,
                if (log.excused) MihrabTheme.colors.goldDecorative.copy(alpha = 0.65f) else Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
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
                        tint = if (log.excused) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Excused / Travel day",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Protects your streak without affecting Qaza",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = log.excused,
                    onCheckedChange = onSetExcused,
                    modifier = Modifier.testTag("calendar_excused_switch")
                )
            }
        }

        Prayer.entries.forEachIndexed { index, prayer ->
            val status = log.statusOf(prayer)
            val isJamaah = log.isJamaah(prayer)
            val note = log.noteFor(prayer)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { notePrayer = prayer }) {
                            Icon(
                                imageVector = Icons.Outlined.EditNote,
                                contentDescription = "Edit ${prayer.displayName} note",
                                tint = if (note.isNotBlank()) MihrabTheme.colors.goldText else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { onToggleJamaah(prayer, !isJamaah) }) {
                            Icon(
                                imageVector = Icons.Outlined.Group,
                                contentDescription = if (isJamaah) "Prayed in Jama'ah" else "Mark as Jama'ah",
                                tint = if (isJamaah) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PrayerStatus.ON_TIME to "On Time",
                        PrayerStatus.LATE to "Late",
                        PrayerStatus.MISSED to "Missed"
                    ).forEach { (choice, label) ->
                        FilterChip(
                            selected = status == choice,
                            onClick = {
                                val next = if (status == choice) PrayerStatus.UNLOGGED else choice
                                onSetStatus(prayer, next)
                            },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (note.isNotBlank()) {
                    Text(
                        text = "\"$note\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            if (index < Prayer.entries.lastIndex) {
                HorizontalDivider(color = MihrabTheme.colors.cardBorder.copy(alpha = 0.6f))
            }
        }
    }

    val activeNotePrayer = notePrayer
    if (activeNotePrayer != null) {
        PrayerNoteDialog(
            prayer = activeNotePrayer,
            dateLabel = dateLabel,
            initialNote = log.noteFor(activeNotePrayer),
            onDismiss = { notePrayer = null },
            onSave = { updated ->
                onSetNote(activeNotePrayer, updated)
                notePrayer = null
            }
        )
    }
}
