package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.auth.configureAppCheck
import com.example.data.AppThemeMode
import com.example.reminders.LocalPreferencesCache
import com.example.ui.AppTourScreen
import com.example.ui.AuthScreen
import com.example.ui.MihrabApp
import com.example.ui.theme.MihrabAppTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            var themeMode by remember { mutableStateOf(LocalPreferencesCache.loadThemeMode(this)) }
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            MihrabAppTheme(darkTheme = darkTheme) {
                MihrabRoot(
                    themeMode = themeMode,
                    onSelectThemeMode = { next ->
                        LocalPreferencesCache.saveThemeMode(this, next)
                        themeMode = next
                    }
                )
            }
        }
    }
}

@Composable
private fun MihrabRoot(
    themeMode: AppThemeMode,
    onSelectThemeMode: (AppThemeMode) -> Unit
) {
    val context = LocalContext.current
    var tourCompleted by remember { mutableStateOf(LocalPreferencesCache.hasCompletedTour(context)) }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    if (!tourCompleted) {
        AppTourScreen(
            isReplay = false,
            onFinish = {
                LocalPreferencesCache.setTourCompleted(context, true)
                tourCompleted = true
            }
        )
        return
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            MihrabApp(
                currentUserId = user.uid,
                themeMode = themeMode,
                onSelectThemeMode = onSelectThemeMode
            )
        }
    }
}
