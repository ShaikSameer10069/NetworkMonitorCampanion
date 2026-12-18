package com.networkmonitor.companion

/**
 * Branch paths on the desktop side are a single string with '>' between the
 * levels ("Lane > Lane 1 > ICS") - see BRANCH_PATH_SEP / splitBranchPath()
 * in mainwindow.h. The API hands us both the full path (group) and its top
 * level (branch) already split out, but we still need the same rules here to
 * show the part *below* the top level on a host row, and to fall back to the
 * same label the desktop uses for an ungrouped host.
 */
const val GROUP_OTHER = "Rooms / Other"

private const val BRANCH_PATH_SEP = '>'

fun splitBranchPath(path: String): List<String> =
    path.split(BRANCH_PATH_SEP).map { it.trim() }.filter { it.isNotEmpty() }

fun joinBranchPath(segments: List<String>): String = segments.joinToString(" > ")

/**
 * Mirrors one entry of the "hosts" array from NetworkMonitor's
 * GET /api/status (see buildStatusJson() in remoteapiserver.cpp on the
 * desktop side) - field names match exactly.
 */
data class HostStatus(
    val name: String,
    val target: String,
    val type: String,
    val group: String,
    val branch: String,
    val status: String,
    val lastChange: String,
    val responseTime: String,
    val uptime: String,
    /**
     * The same three values again, unformatted, for sorting and for the "down
     * for 12m" line on the detail sheet. The desktop's own convention is
     * carried over: -1 means "not known yet" for the two numbers, and 0 means
     * "no timestamp published" for [lastChangeMs].
     */
    val responseMs: Double = -1.0,
    val uptimePct: Double = -1.0,
    val lastChangeMs: Long = 0L
) {
    /**
     * Everything below is computed **once per host**, not on every read.
     *
     * These are read from the Canvas charts, the branch headers and every host
     * row - i.e. potentially on every frame - and each one used to be a `get()`
     * that trimmed, uppercased or re-split a string and allocated as it went.
     * Hosts are rebuilt from scratch on each Firebase snapshot anyway, and that
     * now happens off the main thread, so paying for it there is free.
     */
    val statusCategory: StatusCategory = when (status.trim().uppercase()) {
        "UP" -> StatusCategory.UP
        "DOWN" -> StatusCategory.DOWN
        else -> StatusCategory.UNKNOWN
    }

    /**
     * What the status pill reads. The desktop's pill delegate paints the
     * status string verbatim (statuspilldelegate.cpp:71) - "UP", "DOWN", or
     * "Unknown" - so this app does the same rather than inventing a second
     * vocabulary for the same three states.
     */
    val pillText: String = status.trim().ifEmpty { "Unknown" }

    /**
     * The levels below the top branch, e.g. "Lane 1 > ICS" for a host whose
     * group is "Lane > Lane 1 > ICS" - blank for a host sitting directly in
     * its top-level branch, since the branch header above it already says it.
     */
    val subBranchPath: String = joinBranchPath(splitBranchPath(group).drop(1))

    /**
     * The host row's second line ("192.168.1.10  ·  ICMP  ·  Lane 1 > ICS").
     * Built here because the row rebuilt this list-filter-join on every
     * composition, and rows recompose on every clock tick and every snapshot.
     */
    val metaLine: String = listOf(target, type, subBranchPath)
        .filter { it.isNotBlank() }
        .joinToString("  ·  ")

    /** Lower-cased name, held once so sorting isn't O(n log n) allocations. */
    val nameKey: String = name.lowercase()
}

enum class StatusCategory { UP, DOWN, UNKNOWN }

/** Sort weight for "broken things first": DOWN, then never-checked, then UP. */
val StatusCategory.rank: Int
    get() = when (this) {
        StatusCategory.DOWN -> 0
        StatusCategory.UNKNOWN -> 1
        StatusCategory.UP -> 2
    }

/**
 * Does this host match what someone typed in the dashboard search box? Name,
 * address, check type and branch path are all fair game - searching "lane 1"
 * or "icmp" is as reasonable as searching an IP.
 */
fun HostStatus.matches(query: String): Boolean {
    if (query.isBlank()) return true
    return name.contains(query, ignoreCase = true) ||
        target.contains(query, ignoreCase = true) ||
        type.contains(query, ignoreCase = true) ||
        group.contains(query, ignoreCase = true) ||
        branch.contains(query, ignoreCase = true)
}

/**
 * Applies a [SortMode] to a host list. Hosts whose numbers aren't known yet
 * (-1) sink to the bottom instead of masquerading as the fastest or the worst,
 * and every mode falls back to name order so the list never jitters between
 * two hosts that tie.
 */
fun List<HostStatus>.sortedFor(mode: SortMode): List<HostStatus> = when (mode) {
    SortMode.NAME -> sortedBy { it.nameKey }
    SortMode.DOWN_FIRST -> sortedWith(
        compareBy<HostStatus> { it.statusCategory.rank }.thenBy { it.nameKey }
    )
    SortMode.SLOWEST -> sortedWith(
        compareByDescending<HostStatus> { if (it.responseMs < 0) Double.NEGATIVE_INFINITY else it.responseMs }
            .thenBy { it.nameKey }
    )
    SortMode.WORST_UPTIME -> sortedWith(
        compareBy<HostStatus> { if (it.uptimePct < 0) Double.POSITIVE_INFINITY else it.uptimePct }
            .thenBy { it.nameKey }
    )
}

data class StatusSnapshot(
    val generatedAt: String,
    val hostCount: Int,
    val hosts: List<HostStatus>
) {
    /**
     * Grouped and counted here rather than in the ViewModel's collector, because
     * the collector runs on the main thread and this constructor runs on
     * [kotlinx.coroutines.Dispatchers.Default] as part of parsing the snapshot.
     * By the time the UI sees this, there is nothing left to compute.
     */
    val branches: List<BranchGroup> = hosts.groupByBranch()
    val totalUp: Int = branches.sumOf { it.upCount }
    val totalDown: Int = branches.sumOf { it.downCount }
    val totalUnknown: Int = branches.sumOf { it.unknownCount }
}

/**
 * One point on the uptime history chart - a single past snapshot of the
 * overall counts. The desktop app publishes these under the "history" node
 * in Firebase (see SETUP.md for the exact schema); each is a moment in time
 * with how many hosts were Up / Down / never-checked then.
 */
data class UptimePoint(
    val timestampMillis: Long,
    val up: Int,
    val down: Int,
    val unknown: Int
) {
    val total: Int get() = up + down + unknown
}

/**
 * One entry in the searchable status-change log on the History screen - a
 * single UP<->DOWN flip of one host, reconstructed from the desktop's
 * "history"/"events" transition logs. [timeLabel] is a preformatted, human
 * readable stamp so the list doesn't reformat on every recomposition.
 */
data class HistoryEntry(
    val hostName: String,
    val target: String,
    val from: String,
    val to: String,
    val atMs: Long,
    val timeLabel: String
) {
    /** Canonical UP/DOWN of the resulting state, for colouring the row. */
    val toCategory: StatusCategory
        get() = when (to.trim().uppercase()) {
            "UP" -> StatusCategory.UP
            "DOWN" -> StatusCategory.DOWN
            else -> StatusCategory.UNKNOWN
        }
}

/**
 * What the repository emits for the History screen: the aggregate up/down
 * over-time [points] for the chart, plus the flat per-host change [entries]
 * for the searchable log. Bundled so one Firebase listener feeds both.
 */
data class HistoryData(
    val points: List<UptimePoint> = emptyList(),
    val entries: List<HistoryEntry> = emptyList()
)

/**
 * One bar of the branch chart / one collapsible section of the list. Field
 * names mirror BranchStatusChartWidget::BranchStat (branchstatuschartwidget.h)
 * - upCount = currently UP, downCount = currently DOWN, unknownCount = never
 * checked yet.
 */
data class BranchGroup(
    val name: String,
    val hosts: List<HostStatus>
) {
    val upCount: Int
    val downCount: Int
    val unknownCount: Int

    /**
     * Counted once, in a single pass, instead of once per read.
     *
     * These were `get()`s that each walked [hosts] - and `unknownCount` walked
     * it twice more by calling the other two. The branch chart reads all four
     * per bar per frame and the branch headers read two more each, so a scroll
     * over a few hundred hosts was re-counting them thousands of times a second.
     */
    init {
        var up = 0
        var down = 0
        for (host in hosts) {
            when (host.statusCategory) {
                StatusCategory.UP -> up++
                StatusCategory.DOWN -> down++
                StatusCategory.UNKNOWN -> {}
            }
        }
        upCount = up
        downCount = down
        unknownCount = hosts.size - up - down
    }

    /** Free - a list already knows its own size. */
    val total: Int get() = hosts.size
}

/**
 * Groups by top-level branch, sorted by branch name, hosts sorted by name
 * within each branch - the same rule as refreshChart() in reportswindow.cpp,
 * which gets its ordering free from QMap's ascending-key iteration. An
 * ungrouped host falls back to the desktop's own GROUP_OTHER label rather
 * than a generic "Other", so the phone and the Reports tab name the same
 * bucket the same way.
 */
fun List<HostStatus>.groupByBranch(): List<BranchGroup> {
    return this.groupBy { it.branch.trim().ifEmpty { GROUP_OTHER } }
        .entries
        .sortedBy { it.key }
        .map { (name, hosts) -> BranchGroup(name, hosts.sortedBy { it.nameKey }) }
}
