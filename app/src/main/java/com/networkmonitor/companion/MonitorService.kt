package com.networkmonitor.companion

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps watching the hosts while the app is closed.
 *
 * It runs as a foreground service, which lets it hold its own Firebase
 * listeners after the UI goes away. It watches three things: the host statuses,
 * the desktop heartbeat, and this phone's own connection. Its ongoing
 * notification stays while any host is DOWN or the desktop has stopped
 * reporting. It stops only when the alerts switch is turned off in the app.
 */
class MonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchJob: Job? = null
    private var ticker: Job? = null

    // Written by the watcher coroutines and read by the notification code.
    // The @Synchronized functions below keep those accesses ordered.
    private var previousHosts: List<HostStatus> = emptyList()
    private var liveness = DesktopLiveness()
    private var online = true
    private var downHosts: List<HostStatus> = emptyList()
    private var totalHosts = 0
    private var desktopState = DesktopState.UNKNOWN

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!promoteToForeground()) {
            // Android refused the foreground start; stop instead of crashing.
            stopSelf()
            return START_NOT_STICKY
        }
        startWatching(newSource = intent?.getBooleanExtra(EXTRA_NEW_SOURCE, false) == true)
        return START_STICKY
    }

    override fun onDestroy() {
        ticker?.cancel()
        watchJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(): Boolean {
        HostNotifications.ensureChannels(this)
        val notification = currentNotification()
        return try {
            ServiceCompat.startForeground(
                this,
                HostNotifications.SERVICE_NOTIFICATION_ID,
                notification,
                foregroundType()
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    private fun startWatching(newSource: Boolean) {
        watchJob?.cancel()
        ticker?.cancel()
        if (newSource) {
            // A different database means different hosts and a different desktop;
            // start from a clean baseline so the switch itself raises nothing.
            previousHosts = emptyList()
            liveness = DesktopLiveness()
            desktopState = DesktopState.UNKNOWN
        }

        val repository = StatusRepository(FirebaseConnection.databaseOrDefault(this))
        watchJob = scope.launch {
            launch {
                repository.observeStatus().collect { result ->
                    if (result is StatusResult.Success) onSnapshot(result.snapshot.hosts)
                }
            }
            launch {
                repository.observeHeartbeat().collect { hb -> onHeartbeat(hb) }
            }
            launch {
                repository.observeConnection().collect { isOnline -> onConnection(isOnline) }
            }
        }
        // Re-judge the desktop regularly: silence is the absence of an event,
        // so nothing else would ever notice it.
        ticker = scope.launch {
            while (true) {
                delay(TICK_MS)
                onTick()
            }
        }
    }

    @Synchronized
    private fun onSnapshot(hosts: List<HostStatus>) {
        val alerts = diffAlerts(previousHosts, hosts, System.currentTimeMillis())
        previousHosts = hosts
        downHosts = hosts.filter { it.statusCategory == StatusCategory.DOWN }
        totalHosts = hosts.size
        refreshNotification()
        HostNotifications.postTransitions(this, alerts)
    }

    @Synchronized
    private fun onHeartbeat(hb: DesktopHeartbeat?) {
        if (hb != null) liveness.onHeartbeat(hb, System.currentTimeMillis())
        reevaluateDesktop()
    }

    @Synchronized
    private fun onConnection(isOnline: Boolean) {
        online = isOnline
        reevaluateDesktop()
    }

    @Synchronized
    private fun onTick() = reevaluateDesktop()

    @Synchronized
    private fun reevaluateDesktop() {
        // While this phone is offline its heartbeat view is only cache, so don't judge it.
        val previous = desktopState
        val state = if (online) liveness.stateAt(System.currentTimeMillis()) else previous
        if (state == previous) return
        desktopState = state

        val wasDown = previous == DesktopState.SILENT || previous == DesktopState.STOPPED
        when {
            state == DesktopState.LIVE && wasDown ->
                HostNotifications.postDesktopNotice(
                    this, "Desktop app is reporting again", "Host status is live."
                )
            state == DesktopState.SILENT && previous != DesktopState.SILENT ->
                HostNotifications.postDesktopNotice(
                    this, "Desktop app stopped reporting", "Host status may be out of date."
                )
            state == DesktopState.STOPPED && previous != DesktopState.STOPPED ->
                HostNotifications.postDesktopNotice(
                    this, "Desktop app was closed", "Hosts are no longer being watched from the desktop."
                )
        }
        refreshNotification()
    }

    private fun refreshNotification() {
        HostNotifications.updateServiceNotification(this, downHosts, totalHosts, desktopState)
    }

    private fun currentNotification() =
        HostNotifications.serviceNotification(this, downHosts, totalHosts, desktopState)

    /** Android 14+ wants a declared foreground-service type; older versions ignore it. */
    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0

    companion object {
        private const val EXTRA_NEW_SOURCE = "new_source"
        private const val TICK_MS = 10_000L

        /**
         * Starts the service when [enabled], stops it otherwise. Safe to call
         * repeatedly. Pass [newSource] = true after the Firebase database changes.
         */
        fun sync(context: Context, enabled: Boolean, newSource: Boolean = false) {
            val app = context.applicationContext
            if (enabled) {
                val intent = Intent(app, MonitorService::class.java)
                    .putExtra(EXTRA_NEW_SOURCE, newSource)
                // Android can refuse a background start; the app's own launch still works.
                runCatching { ContextCompat.startForegroundService(app, intent) }
            } else {
                app.stopService(Intent(app, MonitorService::class.java))
            }
        }
    }
}
