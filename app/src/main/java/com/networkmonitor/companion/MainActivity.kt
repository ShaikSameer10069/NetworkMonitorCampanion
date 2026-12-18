package com.networkmonitor.companion

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.networkmonitor.companion.ui.theme.NetworkMonitorTheme

/** The two top-level destinations: the live dashboard and the History log. */
enum class AppScreen { Dashboard, History }

class MainActivity : ComponentActivity() {

    // AndroidViewModel's Application constructor param is resolved
    // automatically by the default factory - no custom Factory needed.
    private val viewModel: MonitorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val systemDark = isSystemInDarkTheme()
            val uiState by viewModel.uiState.collectAsState()
            val prefs by viewModel.prefs.collectAsState()

            // The stored choice decides, and SYSTEM defers to the phone - so a
            // fresh install follows dark mode, and one tap on the toggle makes
            // the choice explicit and sticky from then on.
            val darkTheme = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            var screen by rememberSaveable { mutableStateOf(AppScreen.Dashboard) }
            // What History opens pre-searched: "" for the whole log, or one
            // host's address when you arrive from its detail sheet.
            var historyQuery by rememberSaveable { mutableStateOf("") }

            NotificationPermissionRequest(enabled = prefs.alertsEnabled)

            NetworkMonitorTheme(darkTheme = darkTheme) {
                // No setup/connect step: the app reads what the desktop app
                // publishes to Firebase and goes straight to the dashboard.
                when (screen) {
                    AppScreen.Dashboard -> DashboardScreen(
                        uiState = uiState,
                        prefs = prefs,
                        darkTheme = darkTheme,
                        onRefresh = { viewModel.refreshNow() },
                        onToggleTheme = { viewModel.toggleTheme(systemDark) },
                        onOpenHistory = { query ->
                            historyQuery = query
                            screen = AppScreen.History
                        },
                        onSetFilter = { viewModel.setStatusFilter(it) },
                        onSetSort = { viewModel.setSortMode(it) },
                        onToggleFavourite = { viewModel.toggleFavourite(it) },
                        onSetBranchCollapsed = { branch, collapsed ->
                            viewModel.setBranchCollapsed(branch, collapsed)
                        },
                        onSetAlertsEnabled = { viewModel.setAlertsEnabled(it) },
                        onDismissAlerts = { viewModel.clearAlerts() },
                        currentConfig = { viewModel.currentConfig() },
                        onSaveConfig = { viewModel.saveFirebaseConfig(it) },
                        onResetConfig = { viewModel.resetFirebaseConfig() }
                    )

                    AppScreen.History -> {
                        // The system back gesture should return to the
                        // dashboard, not close the app.
                        BackHandler { screen = AppScreen.Dashboard }
                        HistoryScreen(
                            uiState = uiState,
                            onBack = { screen = AppScreen.Dashboard },
                            onRefresh = { viewModel.refreshNow() },
                            initialQuery = historyQuery
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
    }

    override fun onPause() {
        super.onPause()
        viewModel.onAppPaused()
    }
}

/**
 * Asks for POST_NOTIFICATIONS on Android 13+, and only while alerts are
 * switched on - there is no point prompting someone who turned them off.
 * Either answer is acceptable: refusing only silences the status-bar
 * notification, and the in-app alert banner keeps working either way.
 */
@Composable
private fun NotificationPermissionRequest(enabled: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Nothing to do - the banner does not depend on this. */ }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
