package com.networkmonitor.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts background monitoring after the phone reboots, so hosts keep being
 * watched without opening the app first. Only does anything if alerts are on.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (AppPrefs(context).load().alertsEnabled) {
            MonitorService.sync(context, enabled = true)
        }
    }
}
