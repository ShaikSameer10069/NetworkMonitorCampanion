package com.networkmonitor.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * One host flipping between UP and DOWN, as the UI wants to show it: enough to
 * draw a banner row and to write a notification line.
 */
data class HostAlert(
    val hostName: String,
    val target: String,
    val toCategory: StatusCategory,
    val atMs: Long
) {
    val wentDown: Boolean get() = toCategory == StatusCategory.DOWN
    val headline: String
        get() = if (wentDown) "$hostName is DOWN" else "$hostName is back UP"
}

/**
 * Compares two consecutive snapshots and reports the hosts that actually
 * flipped. Deliberately narrow:
 *  - a host that wasn't in the previous snapshot raises nothing, so adding a
 *    host on the desktop doesn't fire an alert;
 *  - transitions in or out of Unknown are ignored, because "never checked yet"
 *    settling into UP is not news and would fire for every host on first run.
 */
fun diffAlerts(previous: List<HostStatus>, current: List<HostStatus>, atMs: Long): List<HostAlert> {
    if (previous.isEmpty()) return emptyList()
    val before = previous.associateBy({ it.target }, { it.statusCategory })
    val out = ArrayList<HostAlert>()
    for (host in current) {
        val was = before[host.target] ?: continue
        val now = host.statusCategory
        if (was == now) continue
        if (was == StatusCategory.UNKNOWN || now == StatusCategory.UNKNOWN) continue
        out.add(HostAlert(host.name, host.target, now, atMs))
    }
    return out
}

/**
 * Everything the phone shows in the status bar.
 *
 * Two kinds of notification:
 *  - The ONGOING monitoring notification is the foreground notification of
 *    [MonitorService]. Android does not let the user swipe a foreground
 *    service's notification away, so while any host is down, or the desktop
 *    has stopped reporting, it stays and says so. It is rebuilt from the full
 *    current state, so it clears itself once everything recovers.
 *  - Dismissible notices carry the sound: one per host flip, and one per
 *    change in whether the desktop is reporting.
 */
object HostNotifications {

    const val SERVICE_CHANNEL = "monitor_service"
    const val ALERT_CHANNEL = "host_alerts"
    const val SERVICE_NOTIFICATION_ID = 1

    private const val TRANSITION_NOTIFICATION_ID = 2
    private const val DESKTOP_NOTIFICATION_ID = 3
    private const val MAX_LINES = 6

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // LOW keeps the always-on status line silent; the alert channel carries the sound.
        manager.createNotificationChannel(
            NotificationChannel(SERVICE_CHANNEL, "Background monitoring", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps Net Monitor watching in the background and lists hosts that are down."
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, "Host and desktop alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Tells you when a monitored host goes down or comes back up, or when the desktop app stops reporting."
            }
        )
    }

    /** The ongoing notification, built from the full current state. */
    fun serviceNotification(
        context: Context,
        down: List<HostStatus>,
        total: Int,
        desktop: DesktopState
    ): Notification {
        val desktopDown = desktop == DesktopState.SILENT || desktop == DesktopState.STOPPED
        val builder = NotificationCompat.Builder(context, SERVICE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_network)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (down.isEmpty() && !desktopDown) {
            val text = if (total == 0) "Waiting for status from the desktop app"
            else "All $total hosts are up"
            return builder.setContentTitle("Net Monitor").setContentText(text).build()
        }

        val title = when {
            desktopDown && down.isEmpty() -> "Desktop app is not reporting"
            desktopDown -> "Desktop not reporting, ${down.size} host(s) DOWN"
            down.size == 1 -> "${down.first().name} is DOWN"
            else -> "${down.size} hosts are DOWN"
        }
        val contentText = if (desktopDown) {
            "Status may be out of date. Stays until the desktop reports again."
        } else {
            "Stays until ${if (down.size == 1) "it is" else "they are"} back up"
        }

        val lines = buildList {
            if (desktopDown) add(desktopLine(desktop))
            down.forEach { add("${it.name}  ·  ${it.target}") }
        }
        val style = NotificationCompat.InboxStyle()
        lines.take(MAX_LINES).forEach { style.addLine(it) }
        if (lines.size > MAX_LINES) style.setSummaryText("+${lines.size - MAX_LINES} more")

        return builder
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(style)
            .build()
    }

    fun updateServiceNotification(
        context: Context,
        down: List<HostStatus>,
        total: Int,
        desktop: DesktopState
    ) {
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(SERVICE_NOTIFICATION_ID, serviceNotification(context, down, total, desktop))
        }
    }

    /** Posts one dismissible notification for the flips in [alerts]. */
    fun postTransitions(context: Context, alerts: List<HostAlert>) {
        if (alerts.isEmpty()) return
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return

        val builder = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_network)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

        if (alerts.size == 1) {
            val a = alerts.first()
            builder.setContentTitle(a.headline).setContentText(a.target)
        } else {
            val downCount = alerts.count { it.wentDown }
            val title = when (downCount) {
                alerts.size -> "$downCount hosts went down"
                0 -> "${alerts.size} hosts came back up"
                else -> "$downCount down, ${alerts.size - downCount} back up"
            }
            val style = NotificationCompat.InboxStyle()
            alerts.take(MAX_LINES).forEach { style.addLine(it.headline) }
            if (alerts.size > MAX_LINES) style.setSummaryText("+${alerts.size - MAX_LINES} more")
            builder.setContentTitle(title).setContentText(alerts.first().headline).setStyle(style)
        }

        // Missing POST_NOTIFICATIONS throws on Android 13+; that just silences alerts.
        runCatching { compat.notify(TRANSITION_NOTIFICATION_ID, builder.build()) }
    }

    /** A one-line notice about the desktop app itself (reporting again, silent, closed). */
    fun postDesktopNotice(context: Context, title: String, text: String) {
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_network)
            .setContentIntent(openApp(context))
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching { compat.notify(DESKTOP_NOTIFICATION_ID, notification) }
    }

    fun desktopLine(state: DesktopState): String =
        if (state == DesktopState.STOPPED) "Desktop app is closed"
        else "Desktop app stopped reporting"

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
