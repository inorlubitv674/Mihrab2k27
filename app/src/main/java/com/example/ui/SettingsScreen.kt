package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.AppThemeMode
import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.CityPreset
import com.example.data.HighLatRule
import com.example.data.Prayer
import com.example.data.UserPreferences
import com.example.domain.CountryDefaults
import com.example.reminders.LocalPreferencesCache
import com.example.reminders.PrayerReminderScheduler
import com.example.ui.theme.MihrabTheme
import com.example.ui.theme.TabularNumeralStyle
import com.google.firebase.auth.FirebaseUser
import java.time.ZoneId

@Composable
fun SettingsScreen(
    user: FirebaseUser?,
    prefs: UserPreferences,
    themeMode: AppThemeMode,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    isFetchingGps: Boolean,
    onRefreshGps: () -> Unit,
    onSelectCity: (CityPreset) -> Unit,
    onSaveCustomLocation: (label: String, lat: Double, lon: Double, tzId: String) -> Unit,
    onSelectMethod: (CalcMethod) -> Unit,
    onSelectMadhab: (AsrSchool) -> Unit,
    onSelectHighLat: (HighLatRule) -> Unit,
    onUpdateAdjustment: (Prayer, Int) -> Unit,
    onUpdateHijriOffset: (Int) -> Unit,
    onToggleReminders: (Boolean) -> Unit,
    onSelectLeadTime: (Int) -> Unit,
    onOpenTour: () -> Unit,
    onSignOut: () -> Unit,
    onRefreshReminders: () -> Unit = {}
) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    var showCityPicker by remember { mutableStateOf(false) }
    var showCustomCoords by remember { mutableStateOf(false) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) onRefreshGps()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onToggleReminders(true)
    }

    var ringtoneRefreshKey by remember { mutableIntStateOf(0) }
    var activePreview by remember { mutableStateOf<Ringtone?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activePreview?.stop() }
            activePreview = null
        }
    }

    LaunchedEffect(activePreview) {
        val rt = activePreview ?: return@LaunchedEffect
        while (runCatching { rt.isPlaying }.getOrDefault(false)) {
            delay(250L)
        }
        if (activePreview === rt) activePreview = null
    }

    val ringtoneSetting = remember(ringtoneRefreshKey) {
        LocalPreferencesCache.loadRingtone(context)
    }
    val ringtoneDisplayName = remember(ringtoneRefreshKey) {
        PrayerReminderScheduler.resolveRingtoneDisplayName(context)
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            runCatching { activePreview?.stop() }
            activePreview = null
            val pickedUri = result.data?.let { data ->
                IntentCompat.getParcelableExtra(
                    data,
                    RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                    Uri::class.java
                )
            }
            PrayerReminderScheduler.updateNotificationRingtone(context, pickedUri)
            ringtoneRefreshKey++
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var exactAlarmResumeCount by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner, onRefreshReminders) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                exactAlarmResumeCount++
                onRefreshReminders()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasExactAlarm = remember(prefs.remindersEnabled, exactAlarmResumeCount) {
        PrayerReminderScheduler.canScheduleExactAlarms(context)
    }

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
                        text = "Preferences & Sync",
                        style = MaterialTheme.typography.labelMedium,
                        color = MihrabTheme.colors.goldText,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // Account Card
            item(key = "account", contentType = "account") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (user?.photoUrl != null) {
                                AsyncImage(
                                    model = user.photoUrl,
                                    contentDescription = "Google account photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = (user?.displayName?.firstOrNull() ?: user?.email?.firstOrNull() ?: 'M').uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = user?.displayName ?: "Signed in",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = user?.email.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        TextButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }

            // Appearance Card (Light / Dark / System)
            item(key = "appearance", contentType = "appearance") {
                SettingsCard(title = "Appearance", icon = Icons.Outlined.Palette) {
                    Text(
                        text = "Choose how Mihrab looks across all screens.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AppThemeMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = themeMode == mode,
                                onClick = { onSelectThemeMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = AppThemeMode.entries.size
                                ),
                                modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}")
                            ) {
                                Text(mode.label)
                            }
                        }
                    }
                }
            }

            // Location & Timezone Card
            item(key = "location", contentType = "location") {
                SettingsCard(title = "Location & Timezone", icon = Icons.Outlined.LocationOn) {
                    Text(
                        text = prefs.cityLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = String.format(
                            locale,
                            "%.3f°, %.3f°  ·  %s (%s)",
                            prefs.latitude,
                            prefs.longitude,
                            prefs.timezoneId,
                            prefs.locationMode.name
                        ),
                        style = TabularNumeralStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (fine || coarse) {
                                    onRefreshGps()
                                } else {
                                    locationLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            },
                            enabled = !isFetchingGps,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("use_gps_button")
                        ) {
                            if (isFetchingGps) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Auto GPS")
                        }
                        OutlinedButton(
                            onClick = { showCityPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_city_button")
                        ) {
                            Text("Choose City")
                        }
                    }
                    TextButton(
                        onClick = { showCustomCoords = true },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("custom_coords_button")
                    ) {
                        Text("Enter custom coordinates & timezone")
                    }
                }
            }

            // Calculation Preferences Card
            item(key = "calculation", contentType = "calculation") {
                SettingsCard(title = "Prayer Calculation", icon = Icons.Outlined.Tune) {
                    Text("Calculation Method", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "Umm al-Qura automatically adds +30 min to Isha during Ramadan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    CalcMethod.entries.forEach { method ->
                        FilterChip(
                            selected = prefs.calculationMethod == method,
                            onClick = { onSelectMethod(method) },
                            label = { Text(method.label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Asr School (Madhab)", style = MaterialTheme.typography.labelLarge)
                    AsrSchool.entries.forEach { school ->
                        FilterChip(
                            selected = prefs.madhab == school,
                            onClick = { onSelectMadhab(school) },
                            label = { Text(school.label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text("High-Latitude Rule", style = MaterialTheme.typography.labelLarge)
                    HighLatRule.entries.forEach { rule ->
                        FilterChip(
                            selected = prefs.highLatitudeRule == rule,
                            onClick = { onSelectHighLat(rule) },
                            label = { Text(rule.label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MihrabTheme.colors.cardBorder)
                    Spacer(modifier = Modifier.height(10.dp))

                    // Hijri moon-sighting offset (-2..+2)
                    AdjustmentStepperRow(
                        label = "Hijri Date Offset",
                        valueText = String.format(locale, "%+d d", prefs.hijriOffsetDays),
                        onMinus = { onUpdateHijriOffset(prefs.hijriOffsetDays - 1) },
                        onPlus = { onUpdateHijriOffset(prefs.hijriOffsetDays + 1) },
                        minusEnabled = prefs.hijriOffsetDays > -2,
                        plusEnabled = prefs.hijriOffsetDays < 2
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Per-Prayer Adjustments (minutes)", style = MaterialTheme.typography.labelLarge)
                    Prayer.entries.forEach { prayer ->
                        val adj = prefs.adjustmentFor(prayer)
                        AdjustmentStepperRow(
                            label = prayer.displayName,
                            valueText = String.format(locale, "%+d m", adj),
                            onMinus = { onUpdateAdjustment(prayer, adj - 1) },
                            onPlus = { onUpdateAdjustment(prayer, adj + 1) },
                            minusEnabled = adj > -30,
                            plusEnabled = adj < 30
                        )
                    }
                }
            }

            // Reminders Card
            item(key = "reminders", contentType = "reminders") {
                SettingsCard(title = "Prayer Reminders", icon = Icons.Outlined.NotificationsActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable reminders", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = "Reschedules automatically after reboot or DST changes",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.remindersEnabled,
                            onCheckedChange = { enable ->
                                if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) onToggleReminders(true)
                                    else notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onToggleReminders(enable)
                                }
                            },
                            modifier = Modifier.testTag("global_reminders_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Alert timing", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "At time", 10 to "10m early", 15 to "15m early").forEach { (mins, label) ->
                            FilterChip(
                                selected = prefs.leadTimeMinutes == mins,
                                onClick = { onSelectLeadTime(mins) },
                                label = { Text(label) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MihrabTheme.colors.cardBorder)
                    Spacer(modifier = Modifier.height(10.dp))

                    Text("Notification sound", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = ringtoneDisplayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = when {
                                            ringtoneSetting.isSilent -> "Notifications vibrate silently"
                                            ringtoneSetting.customized -> "Custom prayer alert tone"
                                            else -> "System default notification tone"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (!ringtoneSetting.isSilent) {
                                val isPlaying = activePreview?.isPlaying == true
                                IconButton(
                                    onClick = {
                                        if (isPlaying) {
                                            runCatching { activePreview?.stop() }
                                            activePreview = null
                                        } else {
                                            runCatching { activePreview?.stop() }
                                            val uri = PrayerReminderScheduler.resolveSoundUri(context)
                                            if (uri != null) {
                                                val rt = runCatching {
                                                    RingtoneManager.getRingtone(context, uri)
                                                }.getOrNull()
                                                if (rt != null) {
                                                    runCatching { rt.play() }
                                                    activePreview = rt
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("ringtone_preview_button")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop preview" else "Preview sound",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val currentUri = PrayerReminderScheduler.resolveSoundUri(context)
                                val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Prayer notification sound")
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                    putExtra(
                                        RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                                    )
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri)
                                }
                                ringtonePickerLauncher.launch(pickerIntent)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("choose_ringtone_button")
                        ) {
                            Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Choose Sound")
                        }
                        if (ringtoneSetting.customized) {
                            TextButton(
                                onClick = {
                                    runCatching { activePreview?.stop() }
                                    activePreview = null
                                    PrayerReminderScheduler.resetNotificationRingtoneToDefault(context)
                                    ringtoneRefreshKey++
                                },
                                modifier = Modifier.testTag("reset_ringtone_button")
                            ) {
                                Text("Default")
                            }
                        }
                    }

                    if (prefs.remindersEnabled && !hasExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MihrabTheme.colors.lateBg,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Using approximate alarms. Allow exact alarms in system settings for minute-accurate prayer alerts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MihrabTheme.colors.late
                                )
                                TextButton(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        runCatching { context.startActivity(intent) }.onFailure {
                                            val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.fromParts("package", context.packageName, null)
                                            }
                                            runCatching { context.startActivity(detailsIntent) }
                                        }
                                    }
                                ) {
                                    Text("Allow Exact Alarms")
                                }
                            }
                        }
                    }
                }
            }

            // App Tour & Guide Card
            item(key = "tour", contentType = "tour") {
                SettingsCard(title = "App Tour & Guide", icon = Icons.AutoMirrored.Outlined.MenuBook) {
                    Text(
                        text = "Revisit the step-by-step walkthrough covering daily prayer logging, streaks, Qaza, Qibla, Tasbih, alert tones, and home screen widgets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenTour,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("replay_tour_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Open App Tour & Guide")
                    }
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showCityPicker) {
        AlertDialog(
            onDismissRequest = { showCityPicker = false },
            title = { Text("Select City") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CountryDefaults.CURATED_CITIES.forEach { city ->
                        TextButton(
                            onClick = {
                                onSelectCity(city)
                                showCityPicker = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(city.name, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    text = city.timezoneId,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCityPicker = false }) { Text("Close") }
            }
        )
    }

    if (showCustomCoords) {
        CustomLocationDialog(
            currentPrefs = prefs,
            onDismiss = { showCustomCoords = false },
            onSave = { label, lat, lon, tz ->
                onSaveCustomLocation(label, lat, lon, tz)
                showCustomCoords = false
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MihrabTheme.colors.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun AdjustmentStepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusEnabled: Boolean,
    plusEnabled: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMinus, enabled = minusEnabled) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(18.dp))
            }
            Text(
                text = valueText,
                style = TabularNumeralStyle.copy(
                    fontSize = MaterialTheme.typography.labelLarge.fontSize,
                    fontWeight = FontWeight.SemiBold
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 50.dp)
            )
            IconButton(onClick = onPlus, enabled = plusEnabled) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CustomLocationDialog(
    currentPrefs: UserPreferences,
    onDismiss: () -> Unit,
    onSave: (label: String, lat: Double, lon: Double, tzId: String) -> Unit
) {
    var label by remember { mutableStateOf(currentPrefs.cityLabel) }
    var latText by remember { mutableStateOf(currentPrefs.latitude.toString()) }
    var lonText by remember { mutableStateOf(currentPrefs.longitude.toString()) }
    var tzText by remember { mutableStateOf(currentPrefs.timezoneId) }

    val lat = latText.toDoubleOrNull()
    val lon = lonText.toDoubleOrNull()
    val timezone = runCatching { ZoneId.of(tzText.trim()) }.getOrNull()
    val timezoneInvalid = tzText.isNotBlank() && timezone == null
    val valid = lat != null && lat in -90.0..90.0 &&
        lon != null && lon in -180.0..180.0 && timezone != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Location") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(value = label, onValueChange = { label = it.take(80) }, label = { Text("Label") }, singleLine = true)
                OutlinedTextField(value = latText, onValueChange = { latText = it }, label = { Text("Latitude (-90..90)") }, singleLine = true)
                OutlinedTextField(value = lonText, onValueChange = { lonText = it }, label = { Text("Longitude (-180..180)") }, singleLine = true)
                OutlinedTextField(
                    value = tzText,
                    onValueChange = { tzText = it.take(64) },
                    label = { Text("IANA Timezone (e.g. Europe/London)") },
                    singleLine = true,
                    isError = timezoneInvalid,
                    supportingText = {
                        if (timezoneInvalid) Text("Enter a valid IANA timezone")
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (valid && lat != null && lon != null) onSave(label, lat, lon, tzText) },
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
