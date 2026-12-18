package com.networkmonitor.companion

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Human timestamps, in one place. Everything here takes epoch milliseconds and
 * a "now", rather than calling System.currentTimeMillis() internally, so a
 * screen can tick one clock and have every row agree with every other row.
 */

/** "just now" / "4 min ago" / "2 h ago" / "3 d ago". */
fun relativeTime(atMs: Long, nowMs: Long): String {
    if (atMs <= 0L) return "--"
    val diff = nowMs - atMs
    if (diff < 0) return "just now"
    val secs = diff / 1000
    return when {
        secs < 45 -> "just now"
        secs < 90 -> "1 min ago"
        secs < 3600 -> "${secs / 60} min ago"
        secs < 7200 -> "1 h ago"
        secs < 172800 -> "${secs / 3600} h ago"
        else -> "${secs / 86400} d ago"
    }
}

/**
 * How long a state has been in force: "12m", "3h 20m", "2d 4h". Used for the
 * "down for ..." line, where the unit matters more than the precision - nobody
 * reads "down for 2d 4h 13m 6s".
 */
fun elapsedLabel(sinceMs: Long, nowMs: Long): String {
    if (sinceMs <= 0L) return "--"
    val secs = ((nowMs - sinceMs) / 1000).coerceAtLeast(0)
    val days = secs / 86400
    val hours = (secs % 86400) / 3600
    val mins = (secs % 3600) / 60
    return when {
        days > 0 -> if (hours > 0) "${days}d ${hours}h" else "${days}d"
        hours > 0 -> if (mins > 0) "${hours}h ${mins}m" else "${hours}h"
        mins > 0 -> "${mins}m"
        else -> "${secs}s"
    }
}

/** Absolute stamp for tooltips and the shared report: "03/09 14:22". */
fun absoluteTime(atMs: Long): String =
    if (atMs <= 0L) "--"
    else SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(atMs))

/** Cut-off for a [TimeRange], or 0 for "no cut-off". */
fun TimeRange.cutoffMs(nowMs: Long): Long = when (this) {
    TimeRange.DAY -> nowMs - 86_400_000L
    TimeRange.WEEK -> nowMs - 7L * 86_400_000L
    TimeRange.ALL -> 0L
}

/** The label the History screen's range pills show. */
val TimeRange.label: String
    get() = when (this) {
        TimeRange.DAY -> "24h"
        TimeRange.WEEK -> "7d"
        TimeRange.ALL -> "All"
    }
