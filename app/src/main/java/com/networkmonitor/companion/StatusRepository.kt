package com.networkmonitor.companion

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reads the live status the NetworkMonitor desktop app publishes to Firebase
 * Realtime Database. Read-only: the desktop app is the sole writer.
 *
 * The desktop app writes everything under a single [ROOT] wrapper node
 * ("network_monitor"). Live per-host status sits under [PATH_HOSTS] ("hosts")
 * keyed by each host's target with dots turned into underscores
 * (e.g. "192_168_1_10"). Up/down history is NOT an aggregate time-series - it
 * is a per-host transition log: [PATH_HISTORY] ("history/<hostKey>/transitions")
 * is the bulk backlog the desktop writes on "Upload All History", and
 * [PATH_EVENTS] ("events") is the live append-only stream of UP<->DOWN flips.
 * The uptime chart reconstructs a global up/down-over-time series by merging
 * both. A [ValueEventListener] on each node is bridged to a Kotlin [Flow] with
 * callbackFlow so the ViewModel can collect it.
 */
sealed class StatusResult {
    data class Success(val snapshot: StatusSnapshot) : StatusResult()
    data class Error(val message: String) : StatusResult()
}

/**
 * What the hosts listener hands downstream. RTDB delivers every
 * [ValueEventListener] callback on the **main thread**, so the callbacks below
 * do nothing but pass the raw snapshot along; the parsing happens in a `map`
 * on [Dispatchers.Default]. Parsing in the callback instead is what made the
 * UI hitch on every publish from the desktop app.
 */
private sealed class HostsEvent {
    data class Snapshot(val snapshot: DataSnapshot) : HostsEvent()
    data class Failed(val message: String) : HostsEvent()
}

/** The pair of raw history snapshots seen so far, captured at hand-off time. */
private class HistorySnapshots(val history: DataSnapshot?, val events: DataSnapshot?)

class StatusRepository(private val db: FirebaseDatabase) {

    private fun root(): DatabaseReference = db.reference.child(ROOT)

    /**
     * Emits the current status every time the desktop app updates it.
     *
     * `conflate()` matters as much as `flowOn` here: if the desktop publishes
     * three times while we are still parsing the first snapshot, only the
     * newest survives. A dashboard has no use for a snapshot that is already
     * superseded, and parsing all three is exactly how the backlog builds up.
     */
    fun observeStatus(): Flow<StatusResult> = callbackFlow<HostsEvent> {
        val ref: DatabaseReference = root().child(PATH_HOSTS)

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(HostsEvent.Snapshot(snapshot))
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(
                    HostsEvent.Failed(
                        error.message.ifBlank {
                            "Can't read status from Firebase. Check your connection and database rules."
                        }
                    )
                )
            }
        }

        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }
        .conflate()
        .map { event ->
            when (event) {
                is HostsEvent.Snapshot -> StatusResult.Success(parseHosts(event.snapshot))
                is HostsEvent.Failed -> StatusResult.Error(event.message)
            }
        }
        .flowOn(Dispatchers.Default)

    /**
     * Emits the reconstructed up/down-over-time series (oldest-first). It merges
     * two sources the desktop writes, re-emitting whenever either changes:
     *  - [PATH_HISTORY] "history/<hostKey>/transitions" - the bulk backlog the
     *    desktop uploads on demand ("Upload All History").
     *  - [PATH_EVENTS] "events" - the live append-only UP<->DOWN stream, capped
     *    to the most recent [EVENTS_LIMIT] flips so the chart tracks live.
     * If neither node exists the chart just shows its empty state.
     */
    fun observeHistory(): Flow<HistoryData> = callbackFlow<HistorySnapshots> {
        var historySnap: DataSnapshot? = null
        var eventsSnap: DataSnapshot? = null
        var haveHistory = false
        var haveEvents = false

        // Capture the pair and hand it off - nothing is parsed on this thread.
        // The two listeners both land here, so a fresh attach pushes twice;
        // conflation downstream means that costs one parse, not two.
        fun push() {
            if (haveHistory || haveEvents) {
                trySend(HistorySnapshots(historySnap, eventsSnap))
            }
        }

        val historyRef: DatabaseReference = root().child(PATH_HISTORY)
        val eventsQuery: Query = root().child(PATH_EVENTS).limitToLast(EVENTS_LIMIT)

        val historyListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                historySnap = snapshot; haveHistory = true; push()
            }
            override fun onCancelled(error: DatabaseError) {
                haveHistory = true; push()
            }
        }
        val eventsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                eventsSnap = snapshot; haveEvents = true; push()
            }
            override fun onCancelled(error: DatabaseError) {
                haveEvents = true; push()
            }
        }

        historyRef.addValueEventListener(historyListener)
        eventsQuery.addValueEventListener(eventsListener)
        awaitClose {
            historyRef.removeEventListener(historyListener)
            eventsQuery.removeEventListener(eventsListener)
        }
    }
        .conflate()
        .map { buildHistory(it.history, it.events) }
        .flowOn(Dispatchers.Default)

    /**
     * Whether the Realtime Database connection is actually live, from the SDK's
     * own ".info/connected" flag. RTDB serves cached values while offline, so
     * without this the dashboard can happily show minutes-old numbers as if
     * they were current - this is what backs the "Offline" banner.
     */
    fun observeConnection(): Flow<Boolean> = callbackFlow {
        val ref: DatabaseReference = db.getReference(".info/connected")

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.getValue(Boolean::class.java) == true)
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(false)
            }
        }

        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    /**
     * Emits the desktop app's heartbeat, or null if it has never published one.
     * [DesktopLiveness] decides what it means.
     */
    fun observeHeartbeat(): Flow<DesktopHeartbeat?> = callbackFlow<DesktopHeartbeat?> {
        val ref: DatabaseReference = root().child(PATH_HEARTBEAT)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(
                    if (!snapshot.exists()) null
                    else DesktopHeartbeat(
                        seq = snapshot.longField("seq"),
                        atMs = snapshot.longField("atMs"),
                        running = snapshot.child("running").value != false
                    )
                )
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(null)
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    /**
     * Turns the network_monitor/hosts node into a [StatusSnapshot]. Each child
     * is one host keyed by its sanitized target. Fields are read against a few
     * likely names; the target falls back to the child key. Numeric
     * responseTimeMs / uptimePercent use -1 as "unknown" (rendered "--").
     */
    private fun parseHosts(snapshot: DataSnapshot): StatusSnapshot {
        val hosts = ArrayList<HostStatus>()
        for (child in snapshot.children) {
            val target = child.firstString("target", "ip", "host", "address", "hostname")
                .ifBlank { keyToTarget(child.key ?: "") }
            val name = child.firstString("name", "label", "displayName", "title")
                .ifBlank { target }
            val group = child.firstString("group", "path", "category", "branchPath")
            val branch = child.firstString("branch", "branchName")
                .ifBlank { splitBranchPath(group).firstOrNull() ?: "" }

            val rtMs = child.doubleOrNull("responseTimeMs", "responseMs", "latencyMs", "rttMs")
            val responseTime = if (rtMs != null) formatMs(rtMs)
                else child.firstString("responseTime", "latency", "ping", "rtt", "response_time")
                    .ifBlank { "--" }
            val upPct = child.doubleOrNull("uptimePercent", "uptimePct", "uptime")
            val uptime = if (upPct != null) formatPct(upPct)
                else child.firstString("availability").ifBlank { "--" }

            hosts.add(
                HostStatus(
                    name = name,
                    target = target,
                    type = child.firstString("type", "protocol", "checkType", "kind", "mode"),
                    group = group,
                    branch = branch,
                    status = child.parseStatus(),
                    lastChange = child.firstString(
                        "lastChange", "last_change", "lastChanged", "changedAt", "since", "lastSeen"
                    ).ifBlank { "--" },
                    responseTime = responseTime,
                    uptime = uptime,
                    responseMs = rtMs ?: -1.0,
                    uptimePct = upPct ?: -1.0,
                    lastChangeMs = child.longField(
                        "lastChangeMs", "lastChangedMs", "changedAtMs", "sinceMs",
                        "lastChangeAtMs", "lastSeenMs", "atMs", "updatedAtMs"
                    )
                )
            )
        }
        hosts.sortBy { it.nameKey }
        return StatusSnapshot(generatedAt = "", hostCount = hosts.size, hosts = hosts)
    }

    companion object {
        private const val ROOT = "network_monitor"
        private const val PATH_HOSTS = "hosts"
        private const val PATH_HISTORY = "history"
        private const val PATH_HEARTBEAT = "heartbeat"
    }
}
// --- Small typed accessors -------------------------------------------------
// RTDB hands numbers back as Long/Double and the desktop writer's exact field
// names/types aren't guaranteed, so read defensively against several candidate
// keys rather than letting one unexpected value throw and blank the screen.

private fun DataSnapshot.stringField(key: String): String =
    when (val v = child(key).value) {
        null -> ""
        is String -> v.trim()
        is Number, is Boolean -> v.toString()
        else -> ""
    }

/** First non-blank value among [keys], as text. */
private fun DataSnapshot.firstString(vararg keys: String): String {
    for (k in keys) {
        val s = stringField(k)
        if (s.isNotBlank()) return s
    }
    return ""
}

/** First parseable long among [keys], else 0. */
private fun DataSnapshot.longField(vararg keys: String): Long {
    for (k in keys) {
        when (val v = child(k).value) {
            is Number -> return v.toLong()
            is String -> v.toLongOrNull()?.let { return it }
            else -> {}
        }
    }
    return 0L
}

/** First parseable double among [keys], else null. */
private fun DataSnapshot.doubleOrNull(vararg keys: String): Double? {
    for (k in keys) {
        when (val v = child(k).value) {
            is Number -> return v.toDouble()
            is String -> v.toDoubleOrNull()?.let { return it }
            else -> {}
        }
    }
    return null
}

private val UP_WORDS = setOf("true", "1", "yes", "up", "online", "ok", "active")
private val DOWN_WORDS = setOf("false", "0", "no", "down", "offline", "inactive")

/**
 * Reads a host's up/down state without assuming how the desktop app stored it:
 * a status/state string ("UP"/"DOWN"/"online"/...), or a boolean/number flag
 * ("up": true, "online": 1, ...). Returns the canonical "UP"/"DOWN", or "" when
 * it can't tell (rendered as Unknown).
 */
private fun DataSnapshot.parseStatus(): String {
    for (k in listOf("status", "state", "result")) {
        when (val v = child(k).value) {
            is String -> { val n = normalizeStatus(v); if (n.isNotEmpty()) return n }
            is Boolean -> return if (v) "UP" else "DOWN"
            else -> {}
        }
    }
    for (k in listOf("up", "isUp", "online", "reachable", "alive", "ok")) {
        when (val v = child(k).value) {
            is Boolean -> return if (v) "UP" else "DOWN"
            is Number -> return if (v.toInt() != 0) "UP" else "DOWN"
            is String -> {
                val b = v.trim().lowercase()
                if (b in UP_WORDS) return "UP"
                if (b in DOWN_WORDS) return "DOWN"
            }
            else -> {}
        }
    }
    return ""
}

private fun normalizeStatus(raw: String): String {
    val s = raw.trim().uppercase()
    return when {
        s.isEmpty() -> ""
        s.startsWith("UP") || s == "ONLINE" || s == "OK" || s == "ALIVE" ||
            s == "REACHABLE" || s == "ACTIVE" || s == "TRUE" || s == "1" -> "UP"
        s.startsWith("DOWN") || s == "OFFLINE" || s == "DEAD" || s == "UNREACHABLE" ||
            s == "INACTIVE" || s == "FALSE" || s == "0" -> "DOWN"
        else -> ""
    }
}

/**
 * Turns a Firebase host key back into a target. The desktop app can't use '.'
 * in a key, so an IP like 192.168.1.10 is stored as "192_168_1_10"; reverse
 * that for IPv4, and best-effort restore dots for other sanitized names.
 */
private fun keyToTarget(key: String): String {
    if (key.isBlank()) return ""
    val parts = key.split('_')
    val isIpv4 = parts.size == 4 &&
        parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
    return if (isIpv4) parts.joinToString(".") else key.replace('_', '.')
}

/** Response time: desktop uses -1 for "unknown"; otherwise whole milliseconds. */
private fun formatMs(ms: Double): String = if (ms < 0) "--" else "${ms.toLong()} ms"

/** Uptime percent: desktop uses -1 for "unknown"; else 1 decimal, trimmed. */
private fun formatPct(p: Double): String {
    if (p < 0) return "--"
    val rounded = Math.round(p * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) "${rounded.toInt()}%" else "$rounded%"
}

private const val PATH_EVENTS = "events"
private const val EVENTS_LIMIT = 300
private const val MAX_POINTS = 200
private const val MAX_ENTRIES = 300

// The desktop stores no aggregate time-series - only per-host UP<->DOWN flips.
// history/<key>/transitions[] is the uploaded backlog, events is the live
// stream; both share {from, to, atMs}. We merge them into one timeline.
private data class Transition(
    val host: String,
    val name: String,
    val atMs: Long,
    val from: String,
    val to: String
)

/** Collects flips from a per-host history snapshot or a flat events snapshot. */
private fun collectTransitions(
    dst: MutableList<Transition>,
    snapshot: DataSnapshot?,
    perHost: Boolean
) {
    if (snapshot == null) return
    if (perHost) {
        for (hostChild in snapshot.children) {
            val host = hostChild.firstString("target", "ip", "address")
                .ifBlank { keyToTarget(hostChild.key ?: "") }
            val name = hostChild.firstString("name", "label").ifBlank { host }
            for (t in hostChild.child("transitions").children) {
                val atMs = t.longField("atMs", "at", "timestamp", "ts", "time")
                val to = normalizeStatus(t.stringField("to"))
                if (atMs > 0L && to.isNotEmpty()) {
                    dst.add(Transition(host, name, atMs, normalizeStatus(t.stringField("from")), to))
                }
            }
        }
    } else {
        for (e in snapshot.children) {
            val host = e.firstString("target", "ip", "address", "name")
            val name = e.firstString("name", "label").ifBlank { host }
            val atMs = e.longField("atMs", "at", "timestamp", "ts", "time")
            val to = normalizeStatus(e.stringField("to"))
            if (host.isNotBlank() && atMs > 0L && to.isNotEmpty()) {
                dst.add(Transition(host, name, atMs, normalizeStatus(e.stringField("from")), to))
            }
        }
    }
}

/**
 * Turns the two raw transition logs into everything the History screen needs.
 *
 * This used to be two functions, and each of them independently walked both
 * snapshots, built its own de-duplication set and sorted the result - four tree
 * walks and two sorts of the whole backlog for every single Firebase update.
 * Collecting, de-duplicating and sorting once and deriving both outputs from
 * that one list does the same job for roughly half the work.
 */
private fun buildHistory(
    historySnap: DataSnapshot?,
    eventsSnap: DataSnapshot?
): HistoryData {
    val trans = ArrayList<Transition>()
    collectTransitions(trans, historySnap, perHost = true)
    collectTransitions(trans, eventsSnap, perHost = false)
    if (trans.isEmpty()) return HistoryData()

    // The same flip can appear in both history and events - de-duplicate.
    val seen = HashSet<String>(trans.size * 2)
    val unique = ArrayList<Transition>(trans.size)
    for (tr in trans) {
        if (seen.add(tr.host + "|" + tr.atMs + "|" + tr.to)) unique.add(tr)
    }
    // Oldest-first: the chart needs it in this order, and the log reads the
    // same list backwards rather than paying for a second sort.
    unique.sortBy { it.atMs }

    return HistoryData(points = timelineOf(unique), entries = entriesOf(unique))
}

/**
 * Merges the history + events transition logs into an up/down-over-time series.
 * Hosts enter the aggregate as their first known flip occurs (seeded from that
 * flip's `from` state); each distinct timestamp yields one [UptimePoint] with a
 * live count of UP vs DOWN hosts. Capped to the most recent [MAX_POINTS].
 */
private fun timelineOf(unique: List<Transition>): List<UptimePoint> {
    val state = HashMap<String, String>()
    val points = ArrayList<UptimePoint>()
    var i = 0
    while (i < unique.size) {
        val ts = unique[i].atMs
        while (i < unique.size && unique[i].atMs == ts) {
            val tr = unique[i]
            if (tr.host !in state && (tr.from == "UP" || tr.from == "DOWN")) {
                state[tr.host] = tr.from
            }
            state[tr.host] = tr.to
            i++
        }
        var up = 0
        var down = 0
        for (v in state.values) if (v == "UP") up++ else if (v == "DOWN") down++
        points.add(UptimePoint(timestampMillis = ts, up = up, down = down, unknown = 0))
    }

    return if (points.size > MAX_POINTS) {
        points.subList(points.size - MAX_POINTS, points.size).toList()
    } else {
        points
    }
}

/**
 * Flattens the same transitions into a newest-first log of individual UP<->DOWN
 * flips for the searchable History list, capped to the most recent
 * [MAX_ENTRIES]. Takes the oldest-first list and walks it backwards, so the cap
 * also caps the work. Times are preformatted as "dd/MM HH:mm".
 */
private fun entriesOf(unique: List<Transition>): List<HistoryEntry> {
    val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
    val out = ArrayList<HistoryEntry>(minOf(unique.size, MAX_ENTRIES))
    for (i in unique.indices.reversed()) {
        val tr = unique[i]
        out.add(
            HistoryEntry(
                hostName = tr.name,
                target = tr.host,
                from = tr.from.ifBlank { "?" },
                to = tr.to,
                atMs = tr.atMs,
                timeLabel = fmt.format(Date(tr.atMs))
            )
        )
        if (out.size >= MAX_ENTRIES) break
    }
    return out
}
