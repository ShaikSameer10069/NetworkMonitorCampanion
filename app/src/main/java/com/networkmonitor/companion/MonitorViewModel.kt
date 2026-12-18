package com.networkmonitor.companion

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DashboardUiState(
    val branches: List<BranchGroup> = emptyList(),
    val totalUp: Int = 0,
    val totalDown: Int = 0,
    val totalUnknown: Int = 0,
    // The desktop's third stat card is a plain host count (lblTotalCount in
    // mainwindow.ui), which the API sends as "hostCount".
    val totalHosts: Int = 0,
    val history: List<UptimePoint> = emptyList(),
    val historyEntries: List<HistoryEntry> = emptyList(),
    /** Epoch ms of the last successful snapshot, for the "2 min ago" label. */
    val lastUpdatedMs: Long = 0L,
    /** RTDB's own ".info/connected" flag - false means we're showing cache. */
    val isOnline: Boolean = true,
    /** Whether the desktop app is publishing. See [DesktopState]. */
    val desktop: DesktopState = DesktopState.UNKNOWN,
    /** Epoch ms the desktop was last heard from, for the banner. */
    val desktopLastHeardMs: Long = 0L,
    /** Unseen UP/DOWN flips, newest first, for the in-app alert banner. */
    val alerts: List<HostAlert> = emptyList(),
    val errorMessage: String? = null,
    val isLoading: Boolean = true
)

/**
 * Drives the dashboard while the app is open. Notifications are not raised
 * here: [MonitorService] owns those, so they also fire while the app is closed.
 * This ViewModel only fills the in-app banner and the screens.
 */
class MonitorViewModel(application: Application) : AndroidViewModel(application) {

    private val store = FirebaseConfigStore(application)
    private val appPrefs = AppPrefs(application)
    private var repository = StatusRepository(FirebaseConnection.databaseOrDefault(application))

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    /** Everything the person has chosen and expects to survive a restart. */
    private val _prefs = MutableStateFlow(appPrefs.load())
    val prefs: StateFlow<UiPrefs> = _prefs.asStateFlow()

    private var statusJob: Job? = null
    private var historyJob: Job? = null
    private var connectionJob: Job? = null
    private var desktopJob: Job? = null
    private var liveness = DesktopLiveness()

    /** Last snapshot's hosts, kept only to diff the next one for the banner. */
    private var previousHosts: List<HostStatus> = emptyList()

    init {
        // Make sure the background service is running whenever alerts are on.
        MonitorService.sync(application, _prefs.value.alertsEnabled)
        startObserving()
    }

    /** (Re)attach the Firebase listeners. Safe to call repeatedly: it tears
     *  down existing listeners first, so it doubles as the refresh action. */
    private fun startObserving() {
        stopObserving()
        liveness = DesktopLiveness()

        _uiState.value = _uiState.value.copy(isLoading = true)

        statusJob = viewModelScope.launch {
            repository.observeStatus().collect { result ->
                when (result) {
                    is StatusResult.Success -> {
                        val snapshot = result.snapshot
                        val hosts = snapshot.hosts
                        val now = System.currentTimeMillis()

                        val fresh = if (_prefs.value.alertsEnabled) {
                            diffAlerts(previousHosts, hosts, now)
                        } else {
                            emptyList()
                        }
                        previousHosts = hosts

                        _uiState.value = _uiState.value.copy(
                            branches = snapshot.branches,
                            totalUp = snapshot.totalUp,
                            totalDown = snapshot.totalDown,
                            totalUnknown = snapshot.totalUnknown,
                            totalHosts = snapshot.hostCount,
                            lastUpdatedMs = now,
                            alerts = (fresh + _uiState.value.alerts).take(MAX_BANNER_ALERTS),
                            errorMessage = null,
                            isLoading = false
                        )
                    }
                    is StatusResult.Error -> {
                        _uiState.value = _uiState.value.copy(
                            errorMessage = result.message,
                            isLoading = false
                        )
                    }
                }
            }
        }

        historyJob = viewModelScope.launch {
            repository.observeHistory().collect { data ->
                _uiState.value = _uiState.value.copy(
                    history = data.points,
                    historyEntries = data.entries
                )
            }
        }

        connectionJob = viewModelScope.launch {
            repository.observeConnection().collect { online ->
                _uiState.value = _uiState.value.copy(isOnline = online)
            }
        }

        desktopJob = viewModelScope.launch {
            launch {
                repository.observeHeartbeat().collect { hb ->
                    if (hb != null) liveness.onHeartbeat(hb, System.currentTimeMillis())
                    refreshDesktopState()
                }
            }
            while (true) {
                delay(DESKTOP_TICK_MS)
                refreshDesktopState()
            }
        }
    }

    private fun stopObserving() {
        statusJob?.cancel()
        statusJob = null
        historyJob?.cancel()
        historyJob = null
        connectionJob?.cancel()
        connectionJob = null
        desktopJob?.cancel()
        desktopJob = null
    }

    /** Re-judges the desktop. While this phone is offline, keep the last verdict. */
    private fun refreshDesktopState() {
        val current = _uiState.value
        val state = if (current.isOnline) liveness.stateAt(System.currentTimeMillis()) else current.desktop
        _uiState.value = current.copy(desktop = state, desktopLastHeardMs = liveness.lastHeardMs)
    }

    fun refreshNow() {
        startObserving()
    }

    // --- Persisted UI preferences ------------------------------------------

    /** Single write path: mutate the value, then persist it. */
    private fun updatePrefs(block: (UiPrefs) -> UiPrefs) {
        val next = block(_prefs.value)
        _prefs.value = next
        appPrefs.save(next)
    }

    /** Flips light/dark and makes the choice explicit, so it stops following
     *  the system from here on. [systemDark] is what the toggle flips away from
     *  while the mode is still SYSTEM. */
    fun toggleTheme(systemDark: Boolean) = updatePrefs { p ->
        val currentlyDark = when (p.themeMode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
        }
        p.copy(themeMode = if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    fun setStatusFilter(filter: StatusFilter) = updatePrefs { it.copy(statusFilter = filter) }

    fun setSortMode(mode: SortMode) = updatePrefs { it.copy(sortMode = mode) }

    /** The switch starts or stops the background service as well as the banner. */
    fun setAlertsEnabled(enabled: Boolean) {
        updatePrefs { it.copy(alertsEnabled = enabled) }
        MonitorService.sync(getApplication(), enabled)
    }

    fun toggleFavourite(target: String) = updatePrefs { p ->
        p.copy(
            favourites = if (target in p.favourites) p.favourites - target
            else p.favourites + target
        )
    }

    fun setBranchCollapsed(branch: String, collapsed: Boolean) = updatePrefs { p ->
        p.copy(
            collapsedBranches = if (collapsed) p.collapsedBranches + branch
            else p.collapsedBranches - branch
        )
    }

    /** The banner's ✕. Clears the in-app list only; background notifications
     *  are managed by the system and the service. */
    fun clearAlerts() {
        _uiState.value = _uiState.value.copy(alerts = emptyList())
    }

    fun onAppResumed() {
        if (statusJob == null) startObserving()
    }

    fun onAppPaused() {
        // Drop the UI listeners while backgrounded. The background service keeps
        // its own listener, so alerts still arrive. onResume re-attaches and RTDB
        // replays the latest value at once.
        stopObserving()
    }

    // --- Runtime Firebase configuration ------------------------------------

    /** Pre-fills the config dialog: a saved override if there is one, else the
     *  values baked into google-services.json. */
    fun currentConfig(): FirebaseConfig {
        store.load()?.let { return it }
        val opts = runCatching { com.google.firebase.FirebaseApp.getInstance().options }.getOrNull()
        return FirebaseConfig(
            apiKey = opts?.apiKey ?: "",
            appId = opts?.applicationId ?: "",
            projectId = opts?.projectId ?: "",
            databaseUrl = opts?.databaseUrl ?: ""
        )
    }

    /** Persist a new config, rebuild the connection, and restart both the UI
     *  listeners and the background service. Falls back to the default project
     *  and reports the problem if the entered config can't be used. */
    fun saveFirebaseConfig(config: FirebaseConfig) {
        stopObserving()
        FirebaseConnection.deleteSecondaryApp(getApplication())
        store.save(config)
        previousHosts = emptyList()

        val attempt = runCatching { FirebaseConnection.database(getApplication()) }
        if (attempt.isFailure) {
            store.clear()
            _uiState.value = _uiState.value.copy(
                errorMessage = "Couldn't use that Firebase config: " +
                    (attempt.exceptionOrNull()?.message ?: "invalid values") +
                    ". Reverted to the built-in project."
            )
        }
        repository = StatusRepository(FirebaseConnection.databaseOrDefault(getApplication()))
        MonitorService.sync(getApplication(), _prefs.value.alertsEnabled, newSource = true)
        startObserving()
    }

    /** Forget any saved override and go back to google-services.json. */
    fun resetFirebaseConfig() {
        stopObserving()
        FirebaseConnection.deleteSecondaryApp(getApplication())
        store.clear()
        previousHosts = emptyList()
        repository = StatusRepository(FirebaseConnection.defaultDatabase())
        MonitorService.sync(getApplication(), _prefs.value.alertsEnabled, newSource = true)
        startObserving()
    }

    companion object {
        /** The banner shows the newest few flips, not an unbounded log. */
        private const val MAX_BANNER_ALERTS = 8
        private const val DESKTOP_TICK_MS = 10_000L
    }
}
