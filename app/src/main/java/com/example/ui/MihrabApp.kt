package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.signOutFromGoogle
import com.example.data.AppThemeMode
import com.example.data.MihrabRepository
import com.example.data.PrayerLog
import com.example.data.QazaLedger
import com.example.data.QazaPlannerRepository
import com.example.data.TasbihState
import com.example.data.UiState
import com.example.data.UserPreferences
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

enum class MihrabDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    TODAY("today", "Today", Icons.Filled.WbSunny, Icons.Outlined.WbSunny),
    STREAKS("streaks", "Streaks", Icons.Filled.BarChart, Icons.Outlined.BarChart),
    TOOLS("tools", "Tools", Icons.Filled.Explore, Icons.Outlined.Explore),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

@Composable
fun MihrabApp(
    currentUserId: String,
    themeMode: AppThemeMode,
    onSelectThemeMode: (AppThemeMode) -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MihrabViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                MihrabViewModel(
                    userId = currentUserId,
                    repository = MihrabRepository(appContext),
                    plannerRepository = QazaPlannerRepository(),
                    appContext = appContext
                )
            }
        }
    )

    val prefsUi by viewModel.preferencesState.collectAsStateWithLifecycle()
    val logsUi by viewModel.prayerLogsState.collectAsStateWithLifecycle()
    val qazaUi by viewModel.qazaLedgerState.collectAsStateWithLifecycle()
    val tasbihUi by viewModel.tasbihState.collectAsStateWithLifecycle()
    val isFetchingGps by viewModel.isFetchingGps.collectAsStateWithLifecycle()
    val plannerState by viewModel.plannerState.collectAsStateWithLifecycle()
    val streakMetrics by viewModel.streakMetrics.collectAsStateWithLifecycle()

    // Memoized so fallback instances stay stable across recompositions and
    // downstream remember(prefs)/remember(logs) keys don't invalidate needlessly.
    val prefs = remember(prefsUi, currentUserId) {
        (prefsUi as? UiState.Success)?.data ?: UserPreferences(userId = currentUserId)
    }
    val logs: Map<String, PrayerLog> = remember(logsUi) {
        (logsUi as? UiState.Success)?.data ?: emptyMap()
    }
    val qazaLedger = remember(qazaUi, currentUserId) {
        (qazaUi as? UiState.Success)?.data ?: QazaLedger(userId = currentUserId)
    }
    val tasbihState = remember(tasbihUi, currentUserId) {
        (tasbihUi as? UiState.Success)?.data ?: TasbihState(userId = currentUserId)
    }
    val isLoading = prefsUi is UiState.Loading || logsUi is UiState.Loading
    val errorMsg = (prefsUi as? UiState.Error)?.message ?: (logsUi as? UiState.Error)?.message

    var selectedTab by rememberSaveable { mutableStateOf(MihrabDestination.TODAY) }
    var showTourReplay by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    if (showTourReplay) {
        AppTourScreen(
            isReplay = true,
            onFinish = { showTourReplay = false }
        )
        return
    }

    LaunchedEffect(viewModel) {
        viewModel.feedback.collect { event ->
            when (event) {
                is FeedbackEvent.Message -> {
                    snackbarHostState.showSnackbar(event.text, duration = SnackbarDuration.Short)
                }
                is FeedbackEvent.PrayerMissedWithAutoQaza -> {
                    val result = snackbarHostState.showSnackbar(
                        message = "${event.prayer.displayName} added to Qaza ledger",
                        actionLabel = "Undo",
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.undoMissedPrayer(event.dateKey, event.prayer, event.previousStatus)
                    }
                }
                is FeedbackEvent.TasbihRoundComplete -> {
                    snackbarHostState.showSnackbar("Round complete — MashaAllah", duration = SnackbarDuration.Short)
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        MihrabDestination.entries.forEach { dest ->
                            val selected = selectedTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        MihrabDestination.entries.forEach { dest ->
                            val selected = selectedTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    // No Crossfade: it kept the outgoing AND incoming screen composed for
                    // ~300ms, doubling work on every tab tap. A direct swap is instant.
                    run {
                        when (selectedTab) {
                            MihrabDestination.TODAY -> TodayScreen(
                                prefs = prefs,
                                logsByDate = logs,
                                currentStreak = streakMetrics.currentStreak,
                                isLoading = isLoading,
                                errorMessage = errorMsg,
                                onSetStatus = viewModel::setPrayerStatus,
                                onToggleJamaah = viewModel::toggleJamaah,
                                onSetDayExcused = viewModel::setDayExcused,
                                onSetPrayerNote = viewModel::setPrayerNote,
                                onToggleReminder = viewModel::togglePerPrayerReminder,
                                onOpenSettings = { selectedTab = MihrabDestination.SETTINGS }
                            )
                            MihrabDestination.STREAKS -> StreaksQazaScreen(
                                prefs = prefs,
                                metrics = streakMetrics,
                                logsByDate = logs,
                                qazaLedger = qazaLedger,
                                plannerState = plannerState,
                                onSetStatus = viewModel::setPrayerStatus,
                                onToggleJamaah = viewModel::toggleJamaah,
                                onSetDayExcused = viewModel::setDayExcused,
                                onSetPrayerNote = viewModel::setPrayerNote,
                                onToggleAutoTrackQaza = viewModel::updateAutoTrackQaza,
                                onAdjustQaza = viewModel::adjustQaza,
                                onSetBacklog = viewModel::setQazaBacklog,
                                onGeneratePlan = viewModel::generateQazaPlan,
                                onClearPlanner = viewModel::clearPlannerState
                            )
                            MihrabDestination.TOOLS -> ToolsScreen(
                                prefs = prefs,
                                tasbihState = tasbihState,
                                onIncrementTasbih = viewModel::incrementTasbih,
                                onSelectPreset = viewModel::selectTasbihPreset,
                                onResetTasbih = viewModel::resetTasbihCount,
                                onAddCustomPreset = viewModel::addCustomTasbihPreset
                            )
                            MihrabDestination.SETTINGS -> SettingsScreen(
                                user = Firebase.auth.currentUser,
                                prefs = prefs,
                                themeMode = themeMode,
                                onSelectThemeMode = onSelectThemeMode,
                                isFetchingGps = isFetchingGps,
                                onRefreshGps = viewModel::refreshGpsLocation,
                                onSelectCity = viewModel::selectManualCity,
                                onSaveCustomLocation = viewModel::saveCustomCoordinates,
                                onSelectMethod = viewModel::updateCalculationMethod,
                                onSelectMadhab = viewModel::updateMadhab,
                                onSelectHighLat = viewModel::updateHighLatRule,
                                onUpdateAdjustment = viewModel::updatePrayerAdjustment,
                                onUpdateHijriOffset = viewModel::updateHijriOffset,
                                onToggleReminders = viewModel::updateRemindersEnabled,
                                onSelectLeadTime = viewModel::updateLeadTime,
                                onOpenTour = { showTourReplay = true },
                                onSignOut = {
                                    signOutFromGoogle(credentialManager, scope)
                                },
                                onRefreshReminders = viewModel::refreshReminders
                            )
                        }
                    }
                }
            }
        }
    }
}
