package com.networkmonitor.companion

/** What the phone can tell about the desktop app right now. */
enum class DesktopState {
    /** No heartbeat seen yet. */
    UNKNOWN,
    /** Heartbeat is advancing. */
    LIVE,
    /** Heartbeat has stopped advancing, but the desktop never said it closed. */
    SILENT,
    /** The desktop announced a deliberate shutdown. */
    STOPPED
}

/** One heartbeat as written by the desktop app to <root>/heartbeat. */
data class DesktopHeartbeat(val seq: Long, val atMs: Long, val running: Boolean)

/**
 * Judges whether the desktop app is alive from its heartbeat.
 *
 * It never compares the desktop's clock with the phone's to decide staleness.
 * It only checks whether [DesktopHeartbeat.seq] changed and how long ago the
 * phone noticed that change. Clock skew between the two machines therefore
 * can't cause a false alarm. The first heartbeat ever seen has no earlier
 * change to compare against, so its own timestamp is used as the baseline.
 */
class DesktopLiveness(private val staleAfterMs: Long = STALE_AFTER_MS) {

    private var seen = false
    private var running = true
    private var lastSeq = -1L
    private var lastChangeMs = 0L

    fun onHeartbeat(hb: DesktopHeartbeat, nowMs: Long) {
        running = hb.running
        if (!seen) {
            seen = true
            lastSeq = hb.seq
            lastChangeMs = if (hb.atMs > 0L) hb.atMs else nowMs
        } else if (hb.seq != lastSeq) {
            lastSeq = hb.seq
            lastChangeMs = nowMs
        }
    }

    fun stateAt(nowMs: Long): DesktopState = when {
        !seen -> DesktopState.UNKNOWN
        !running -> DesktopState.STOPPED
        nowMs - lastChangeMs > staleAfterMs -> DesktopState.SILENT
        else -> DesktopState.LIVE
    }

    /** Epoch ms the desktop was last heard from, or 0 if never. */
    val lastHeardMs: Long get() = if (seen) lastChangeMs else 0L

    companion object {
        /** The desktop beats every 30 s; three missed beats means it's silent. */
        const val STALE_AFTER_MS = 90_000L
    }
}
