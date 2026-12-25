package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MihrabTheme
import kotlinx.coroutines.launch

private data class TourTip(
    val icon: ImageVector,
    val heading: String,
    val detail: String
)

private data class TourStep(
    val badge: String,
    val title: String,
    val summary: String,
    val tips: List<TourTip>
)

private val MIHRAB_TOUR_STEPS = listOf(
    TourStep(
        badge = "WELCOME",
        title = "Your Calm Prayer Sanctuary",
        summary = "Mihrab brings all five daily prayers, schedules, streaks, Qaza tracking, Qibla, and Tasbih together in one quiet, focused companion.",
        tips = listOf(
            TourTip(Icons.Outlined.GridView, "Four simple tabs", "Move easily between Today, Streaks, Tools, and Settings using the bottom bar (or side rail on tablets)."),
            TourTip(Icons.Outlined.CloudDone, "Private cloud sync", "Your history stays encrypted and synced privately to your Google account across devices."),
            TourTip(Icons.Outlined.Restore, "Replay anytime", "You can revisit this full guide whenever you like from the Settings tab.")
        )
    ),
    TourStep(
        badge = "TODAY TAB",
        title = "Daily Prayer Log & Date Strip",
        summary = "See your next prayer countdown, Hijri date, and sunrise at a glance—and log every prayer in a single tap.",
        tips = listOf(
            TourTip(Icons.Outlined.CalendarToday, "Today stays centered", "The 7-day strip keeps today in the middle box with 3 days before and 3 ahead. Your selected date glows with a gold outline."),
            TourTip(Icons.Outlined.CheckCircle, "Tap to log status", "Mark any prayer On Time, Late, or Missed. Tap an active status again to clear it back to Unlogged."),
            TourTip(Icons.Outlined.Group, "Jama'ah & bells", "Use the group icon to record praying in congregation and the bell icon to toggle reminders per prayer.")
        )
    ),
    TourStep(
        badge = "STREAKS TAB",
        title = "Consistency & 28-Day Heatmap",
        summary = "Build lasting habits with honest, clearly defined streaks that update instantly whenever you log a prayer.",
        tips = listOf(
            TourTip(Icons.Outlined.CheckCircle, "Perfect days", "Completing all 5 prayers (On Time or Late) earns a perfect day that extends your current streak."),
            TourTip(Icons.Outlined.GridView, "28-day emerald grid", "Scan your last four weeks of worship at a glance—brighter cells mark fuller, consistent days."),
            TourTip(Icons.Outlined.Tune, "30-day completion rate", "Shows how many prayers you completed out of 150 over the past month, alongside your best streak ever.")
        )
    ),
    TourStep(
        badge = "STREAKS & QAZA",
        title = "Automatic Qaza Makeup Ledger",
        summary = "Keep track of missed prayers effortlessly without double-counting, and build a calm catch-up plan when ready.",
        tips = listOf(
            TourTip(Icons.Outlined.HistoryEdu, "Auto-linked to daily logs", "When Auto-track Qaza is on, marking a prayer Missed adds +1 to your ledger immediately—with a quick Undo option."),
            TourTip(Icons.Outlined.TouchApp, "Track makeup prayers", "Use the +1 / −1 buttons to log made-up prayers safely at zero or above, or enter an estimated starting backlog."),
            TourTip(Icons.Outlined.AutoAwesome, "Optional Plan My Qaza", "Open the planner anytime for a personalized makeup schedule based on your remaining count and daily pace.")
        )
    ),
    TourStep(
        badge = "TOOLS TAB",
        title = "Qibla Compass & Digital Tasbih",
        summary = "Two everyday companions built directly into Mihrab with gentle haptic cues and offline sensor support.",
        tips = listOf(
            TourTip(Icons.Outlined.Explore, "True Qibla direction", "Hold your phone flat. Mihrab adjusts for magnetic declination and locks in gold with a soft buzz within ±5° of the Kaaba."),
            TourTip(Icons.Outlined.TouchApp, "Tap-anywhere Tasbih", "Count dhikr smoothly with presets like SubhanAllah (33), Alhamdulillah (33), and Allahu Akbar (34)—or add your own."),
            TourTip(Icons.Outlined.Vibration, "Rounds & lifetime total", "Watch the concentric ring fill each round while your lifetime total stays safely synced to your account.")
        )
    ),
    TourStep(
        badge = "SETTINGS TAB",
        title = "Prayer Times & Custom Alert Sounds",
        summary = "Fine-tune calculation methods, location, reminders, and your preferred notification ringtone.",
        tips = listOf(
            TourTip(Icons.Outlined.LocationOn, "GPS or manual city", "Tap Auto GPS for automatic detection, pick from curated cities, or enter custom coordinates and IANA timezone."),
            TourTip(Icons.Outlined.Tune, "Calculation accuracy", "Choose MWL, ISNA, Umm al-Qura (+30m Ramadan Isha), Egyptian, or Karachi, plus Hanafi/Standard Asr and minute offsets."),
            TourTip(Icons.Outlined.MusicNote, "Pick your alert ringtone", "Select any device notification tone or Silent mode, preview it right in Settings, and let Mihrab auto-reschedule after reboot or DST.")
        )
    ),
    TourStep(
        badge = "HOME SCREEN",
        title = "Widgets & Ready to Begin",
        summary = "Keep prayer times right on your home screen and sign in once to keep your prayers synced everywhere.",
        tips = listOf(
            TourTip(Icons.Outlined.Widgets, "Add Mihrab widgets", "Long-press your Android home screen → Widgets → Mihrab to place Next Prayer or Daily Times widgets."),
            TourTip(Icons.Outlined.Alarm, "Always up to date", "Widgets refresh automatically when you log prayers, change settings, or tap the widget refresh icon."),
            TourTip(Icons.Outlined.NotificationsActive, "Enable permissions when needed", "Mihrab only asks for location or notification permission when you turn on Auto GPS or Reminders.")
        )
    )
)

@Composable
fun AppTourScreen(
    isReplay: Boolean,
    onFinish: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { MIHRAB_TOUR_STEPS.size })
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == MIHRAB_TOUR_STEPS.lastIndex
    val progress = (pagerState.currentPage + 1f) / MIHRAB_TOUR_STEPS.size

    BackHandler {
        if (pagerState.currentPage > 0) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        } else if (isReplay) {
            onFinish()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: Step indicator + Skip/Close
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Step ${pagerState.currentPage + 1} of ${MIHRAB_TOUR_STEPS.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MihrabTheme.colors.goldText,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = onFinish,
                        modifier = Modifier.testTag("tour_skip_button")
                    ) {
                        Text(if (isReplay) "Close" else "Skip Tour")
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Main Pager Content
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { pageIndex ->
                val step = MIHRAB_TOUR_STEPS[pageIndex]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    TourStepVisual(stepIndex = pageIndex)

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            color = MihrabTheme.colors.goldBg,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MihrabTheme.colors.goldDecorative.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = step.badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MihrabTheme.colors.goldText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = step.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Step-by-step usage guide rows
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            step.tips.forEach { tip ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                                    ) {
                                        Icon(
                                            imageVector = tip.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = tip.heading,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = tip.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom Navigation: Dots + Back / Next / Get Started
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(MIHRAB_TOUR_STEPS.size) { index ->
                        val selected = index == pagerState.currentPage
                        val dotWidth by animateDpAsState(
                            targetValue = if (selected) 22.dp else 7.dp,
                            animationSpec = spring(),
                            label = "tour_dot_width"
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (selected) MaterialTheme.colorScheme.primary else MihrabTheme.colors.cardBorder,
                            label = "tour_dot_color"
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .width(dotWidth)
                                .height(7.dp)
                                .clip(RoundedCornerShape(50))
                                .background(dotColor)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pagerState.currentPage > 0) {
                        OutlinedButton(
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("tour_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Back")
                        }
                    }

                    Button(
                        onClick = {
                            if (isLastPage) {
                                onFinish()
                            } else {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("tour_next_button")
                    ) {
                        Text(
                            text = when {
                                isLastPage && isReplay -> "Done"
                                isLastPage -> "Get Started"
                                else -> "Next"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (!isLastPage) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
