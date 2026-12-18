package com.networkmonitor.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.networkmonitor.companion.ui.theme.LocalPalette
import com.networkmonitor.companion.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * The live dashboard. Reads a [DashboardUiState] the ViewModel assembled from
 * Firebase and a [UiPrefs] of remembered choices; every change it wants to make
 * to those choices goes back out through a callback, so this screen owns no
 * state that should outlive it.
 */
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    prefs: UiPrefs,
    darkTheme: Boolean,
    onRefresh: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenHistory: (String) -> Unit,
    onSetFilter: (StatusFilter) -> Unit,
    onSetSort: (SortMode) -> Unit,
    onToggleFavourite: (String) -> Unit,
    onSetBranchCollapsed: (String, Boolean) -> Unit,
    onSetAlertsEnabled: (Boolean) -> Unit,
    onDismissAlerts: () -> Unit,
    /**
     * Read lazily, and only when the dialog opens. Reading it eagerly meant a
     * SharedPreferences load plus a [com.google.firebase.FirebaseApp] lookup on
     * every single recomposition of the dashboard - including the twice-a-minute
     * clock tick - to fill a dialog that is almost never on screen.
     */
    currentConfig: () -> FirebaseConfig = { FirebaseConfig.EMPTY },
    onSaveConfig: (FirebaseConfig) -> Unit = {},
    onResetConfig: () -> Unit = {}
) {
    val pal = LocalPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var showConfig by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var detailHost by remember { mutableStateOf<HostStatus?>(null) }

    // One clock for every relative label on the screen, so "2 min ago" on two
    // different rows can never disagree. Half-minute ticks are plenty for text
    // that only changes once a minute.
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val q = query.trim()

    // Search + status filter + sort, applied per branch. A branch whose hosts
    // all get filtered out disappears rather than sitting there empty.
    val visibleBranches = remember(uiState.branches, prefs.statusFilter, prefs.sortMode, q) {
        uiState.branches.mapNotNull { branch ->
            val hosts = branch.hosts
                .filter { it.matches(q) && prefs.statusFilter.accepts(it.statusCategory) }
                .sortedFor(prefs.sortMode)
            if (hosts.isEmpty()) null else branch.copy(hosts = hosts)
        }
    }

    val pinned = remember(uiState.branches, prefs.favourites, prefs.statusFilter, prefs.sortMode, q) {
        if (prefs.favourites.isEmpty()) emptyList()
        else uiState.branches.flatMap { it.hosts }
            .filter {
                it.target in prefs.favourites &&
                    it.matches(q) &&
                    prefs.statusFilter.accepts(it.statusCategory)
            }
            .sortedFor(prefs.sortMode)
    }

    if (showConfig) {
        // Held for as long as the dialog is open, so recompositions behind it
        // don't re-read preferences; re-read next time it opens.
        val configNow = remember { currentConfig() }
        FirebaseConfigDialog(
            current = configNow,
            onDismiss = { showConfig = false },
            onSave = {
                onSaveConfig(it)
                showConfig = false
            },
            onReset = {
                onResetConfig()
                showConfig = false
            }
        )
    }

    val host = detailHost
    if (host != null) {
        // The whole change log was being scanned inline in composition, so the
        // clock tick behind the open sheet re-filtered every entry. It only
        // depends on the log and which host is open.
        val changes = remember(uiState.historyEntries, host) {
            uiState.historyEntries.filter {
                it.target == host.target || it.hostName == host.name
            }
        }
        HostDetailDialog(
            host = host,
            changes = changes,
            isFavourite = host.target in prefs.favourites,
            nowMs = nowMs,
            onToggleFavourite = { onToggleFavourite(host.target) },
            onViewHistory = {
                detailHost = null
                onOpenHistory(host.target.ifBlank { host.name })
            },
            onDismiss = { detailHost = null }
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(pal.card)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        GlyphButton(glyph = "☰", onClick = { menuOpen = true })
                        DashboardMenu(
                            expanded = menuOpen,
                            prefs = prefs,
                            onDismiss = { menuOpen = false },
                            onOpenHistory = { onOpenHistory("") },
                            onSetFilter = onSetFilter,
                            onSetSort = onSetSort,
                            onSetAlertsEnabled = onSetAlertsEnabled,
                            onShare = {
                                shareText(context, statusReport(uiState, nowMs))
                            },
                            onCopy = {
                                clipboard.setText(AnnotatedString(statusReport(uiState, nowMs)))
                            }
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(
                                when {
                                    !uiState.isOnline -> pal.warn
                                    uiState.totalDown > 0 -> pal.down
                                    else -> pal.up
                                },
                                CircleShape
                            )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Network Monitor",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlyphButton(glyph = if (darkTheme) "☀" else "☾", onClick = onToggleTheme)
                    GlyphButton(glyph = "⚙", onClick = { showConfig = true })
                    GlyphButton(glyph = "↻", onClick = onRefresh)
                }
            }
            Text(
                text = subtitleFor(uiState, prefs, nowMs),
                fontSize = 11.sp,
                color = pal.textMuted,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("Search host, IP, type or branch") },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    GlyphButton(glyph = "✕", onClick = { query = "" })
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!uiState.isOnline) {
                item { OfflineBanner(uiState = uiState, nowMs = nowMs, pal = pal) }
            }

            val desktopDown = uiState.desktop == DesktopState.SILENT ||
                uiState.desktop == DesktopState.STOPPED
            if (desktopDown) {
                item { DesktopBanner(uiState = uiState, nowMs = nowMs, pal = pal) }
            }

            if (uiState.alerts.isNotEmpty()) {
                item {
                    AlertBanner(
                        alerts = uiState.alerts,
                        nowMs = nowMs,
                        pal = pal,
                        onDismiss = onDismissAlerts
                    )
                }
            }

            item { HealthCard(uiState = uiState, pal = pal) }

            val err = uiState.errorMessage
            if (err != null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(pal.downSoft, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(err, color = pal.down, fontSize = 12.5.sp)
                    }
                }
            }
            if (pinned.isNotEmpty()) {
                item {
                    PinnedCard(
                        hosts = pinned,
                        pal = pal,
                        favourites = prefs.favourites,
                        onHostClick = { detailHost = it },
                        onToggleFavourite = onToggleFavourite
                    )
                }
            }

            item {
                ChartCard(title = "By branch", pal = pal) {
                    BranchStatusChart(
                        branches = uiState.branches,
                        palette = pal,
                        modifier = Modifier.fillMaxWidth().height(BranchChartHeight)
                    )
                }
            }

            if (uiState.branches.isEmpty()) {
                item {
                    EmptyNote(
                        text = if (uiState.isLoading) "Connecting to Firebase…"
                        else "No hosts published yet. Make sure the desktop app is running and set to publish.",
                        pal = pal
                    )
                }
            } else if (visibleBranches.isEmpty()) {
                item {
                    EmptyNote(
                        text = when {
                            q.isNotEmpty() -> "Nothing matches \"$q\"."
                            prefs.statusFilter == StatusFilter.DOWN -> "Nothing is down right now."
                            prefs.statusFilter == StatusFilter.UP -> "Nothing is up right now."
                            else -> "No hosts to show."
                        },
                        pal = pal
                    )
                }
            }

            items(visibleBranches, key = { it.name }) { branch ->
                // A search narrows things down on purpose, so keep every
                // matching branch open while the box has text in it.
                val expanded = q.isNotEmpty() || branch.name !in prefs.collapsedBranches
                BranchSection(
                    branch = branch,
                    expanded = expanded,
                    pal = pal,
                    favourites = prefs.favourites,
                    onToggle = { onSetBranchCollapsed(branch.name, expanded) },
                    onHostClick = { detailHost = it },
                    onToggleFavourite = onToggleFavourite
                )
            }

        }

    }
}

/**
 * The app's only button style: a glyph in a tappable square. Material's
 * IconButton would need vector assets for ☰ / ☀ / ⚙ / ↻, and the desktop app
 * paints these same characters as text, so text is what this uses too.
 */
@Composable
private fun GlyphButton(glyph: String, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = glyph, fontSize = 17.sp, color = pal.textMuted)
    }
}

/** A titled card wrapper, so the chart and the list sections match. */
@Composable
private fun ChartCard(title: String, pal: Palette, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = pal.card)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

/** Centred grey note used for "nothing here" and "nothing matches" states. */
@Composable
private fun EmptyNote(text: String, pal: Palette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(pal.card, RoundedCornerShape(14.dp))
            .padding(vertical = 26.dp, horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            color = pal.textMuted,
            textAlign = TextAlign.Center
        )
    }
}

/** Small "3 up" style count chip in a branch header. */
@Composable
private fun StatusCountPill(count: Int, label: String, colour: Color, soft: Color) {
    Box(
        modifier = Modifier
            .background(soft, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = "$count $label",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = colour
        )
    }
}

/**
 * One card in place of the desktop's three stat cards: the ring carries the
 * up/down split as a single percentage, the legend beside it still spells out
 * the exact counts, and the host total sits underneath - the same number
 * lblTotalCount shows on the PC.
 */
@Composable
private fun HealthCard(uiState: DashboardUiState, pal: Palette) {
    val hostWord = if (uiState.totalHosts == 1) "host" else "hosts"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = pal.card)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HealthRing(
                up = uiState.totalUp,
                down = uiState.totalDown,
                unknown = uiState.totalUnknown,
                palette = pal,
                modifier = Modifier.size(HealthRingSize)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                HealthRingLegend(
                    up = uiState.totalUp,
                    down = uiState.totalDown,
                    unknown = uiState.totalUnknown,
                    palette = pal
                )
                Spacer(Modifier.height(9.dp))
                Text(
                    text = "${uiState.totalHosts} $hostWord monitored",
                    fontSize = 11.5.sp,
                    color = pal.textMuted
                )
            }
        }
    }
}

/**
 * Shown while RTDB reports itself disconnected. Firebase keeps serving the
 * cached snapshot in that state, which is useful but silently stale - so the
 * banner says how old the data actually is instead of letting a frozen "3 up"
 * pass for live truth.
 */
@Composable
private fun OfflineBanner(uiState: DashboardUiState, nowMs: Long, pal: Palette) {
    val stamp = if (uiState.lastUpdatedMs > 0L) relativeTime(uiState.lastUpdatedMs, nowMs) else "never"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(pal.accentSoft, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(8.dp).background(pal.warn, CircleShape))
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Offline - showing the last snapshot",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Can't reach Firebase. Data as of $stamp.",
                fontSize = 11.5.sp,
                color = pal.textMuted
            )
        }
    }
}

/**
 * UP/DOWN flips seen since the app was opened. This is the in-app half of the
 * alerting the person asked for - the notification is the other half - and it
 * is dismissible because it is informational, not a task list.
 */
@Composable
private fun AlertBanner(
    alerts: List<HostAlert>,
    nowMs: Long,
    pal: Palette,
    onDismiss: () -> Unit
) {
    val downCount = alerts.count { it.wentDown }
    val tint = if (downCount > 0) pal.down else pal.up
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (downCount > 0) pal.downSoft else pal.upSoft, RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (alerts.size == 1) "1 status change" else "${alerts.size} status changes",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = tint,
                modifier = Modifier.weight(1f)
            )
            GlyphButton(glyph = "✕", onClick = onDismiss)
        }
        for (alert in alerts.take(MAX_BANNER_LINES)) {
            AlertLine(alert = alert, nowMs = nowMs, pal = pal)
        }
        if (alerts.size > MAX_BANNER_LINES) {
            Text(
                text = "+${alerts.size - MAX_BANNER_LINES} more",
                fontSize = 11.sp,
                color = pal.textMuted,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
    }
}

/** The banner lists the newest few flips and counts the rest. */
private const val MAX_BANNER_LINES = 4

@Composable
private fun AlertLine(alert: HostAlert, nowMs: Long, pal: Palette) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 3.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(if (alert.wentDown) pal.down else pal.up, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = alert.headline,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = relativeTime(alert.atMs, nowMs),
            fontSize = 11.sp,
            color = pal.textMuted,
            maxLines = 1
        )
    }
}

/**
 * Pinned hosts, lifted out of their branches and stacked at the top. The same
 * host still appears in its branch below - this is a shortcut, not a move, so
 * the branch counts stay honest.
 */
@Composable
private fun PinnedCard(
    hosts: List<HostStatus>,
    pal: Palette,
    favourites: Set<String>,
    onHostClick: (HostStatus) -> Unit,
    onToggleFavourite: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = pal.card)
    ) {
        Column(modifier = Modifier.padding(vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "★", fontSize = 13.sp, color = pal.warn)
                Spacer(Modifier.width(6.dp))
                Text(text = "Pinned", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(text = "${hosts.size}", fontSize = 12.sp, color = pal.textMuted)
            }
            Spacer(Modifier.height(4.dp))
            for (host in hosts) {
                HostRow(
                    host = host,
                    pal = pal,
                    isFavourite = host.target in favourites,
                    onClick = { onHostClick(host) },
                    onToggleFavourite = { onToggleFavourite(host.target) }
                )
            }
        }
    }
}

/**
 * One collapsible branch. The header keeps its own counts even while collapsed,
 * so a shut branch still tells you whether anything inside it is broken; the
 * open/closed choice is persisted by the caller.
 */
@Composable
private fun BranchSection(
    branch: BranchGroup,
    expanded: Boolean,
    pal: Palette,
    favourites: Set<String>,
    onToggle: () -> Unit,
    onHostClick: (HostStatus) -> Unit,
    onToggleFavourite: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = pal.card)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (expanded) "▾" else "▸",
                    fontSize = 12.sp,
                    color = pal.textMuted
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = branch.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (branch.downCount > 0) {
                    StatusCountPill(branch.downCount, "down", pal.down, pal.downSoft)
                    Spacer(Modifier.width(5.dp))
                }
                StatusCountPill(branch.upCount, "up", pal.up, pal.upSoft)
            }
            if (expanded) {
                HorizontalDivider(color = pal.border)
                Spacer(Modifier.height(4.dp))
                for (host in branch.hosts) {
                    HostRow(
                        host = host,
                        pal = pal,
                        isFavourite = host.target in favourites,
                        onClick = { onHostClick(host) },
                        onToggleFavourite = { onToggleFavourite(host.target) }
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

/**
 * One host. Tapping the row opens the detail sheet; tapping the star pins it.
 * The second line packs address, check type and the levels below the branch
 * into one muted line, which is what the desktop's extra columns carry.
 */
@Composable
private fun HostRow(
    host: HostStatus,
    pal: Palette,
    isFavourite: Boolean,
    onClick: () -> Unit,
    onToggleFavourite: () -> Unit
) {
    val dot = when (host.statusCategory) {
        StatusCategory.UP -> pal.up
        StatusCategory.DOWN -> pal.down
        StatusCategory.UNKNOWN -> pal.unknown
    }
    val meta = host.metaLine

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(9.dp).background(dot, CircleShape))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = host.name,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    fontSize = 11.sp,
                    color = pal.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = host.responseTime.ifBlank { "--" },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = dot,
                maxLines = 1
            )
            Text(
                text = host.uptime.ifBlank { "--" },
                fontSize = 10.5.sp,
                color = pal.textMuted,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onToggleFavourite),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isFavourite) "★" else "☆",
                fontSize = 14.sp,
                color = if (isFavourite) pal.warn else pal.textMuted
            )
        }
    }
}

/**
 * The ☰ menu: navigation, the two export actions, and every remembered choice
 * (filter, sort, alerts) with a ✓ against whichever one is live. Putting the
 * choices here instead of on chips keeps the screen itself uncluttered, which
 * is where the person asked for them.
 */
@Composable
private fun DashboardMenu(
    expanded: Boolean,
    prefs: UiPrefs,
    onDismiss: () -> Unit,
    onOpenHistory: () -> Unit,
    onSetFilter: (StatusFilter) -> Unit,
    onSetSort: (SortMode) -> Unit,
    onSetAlertsEnabled: (Boolean) -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit
) {
    val pal = LocalPalette.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("History", fontSize = 13.5.sp) },
            onClick = {
                onDismiss()
                onOpenHistory()
            }
        )
        DropdownMenuItem(
            text = { Text("Share status", fontSize = 13.5.sp) },
            onClick = {
                onDismiss()
                onShare()
            }
        )
        DropdownMenuItem(
            text = { Text("Copy status", fontSize = 13.5.sp) },
            onClick = {
                onDismiss()
                onCopy()
            }
        )
        HorizontalDivider(color = pal.border)
        MenuSectionLabel(text = "SHOW", pal = pal)
        for (filter in StatusFilter.entries) {
            MenuCheckItem(
                label = filter.label,
                checked = prefs.statusFilter == filter,
                pal = pal,
                onClick = {
                    onDismiss()
                    onSetFilter(filter)
                }
            )
        }
        HorizontalDivider(color = pal.border)
        MenuSectionLabel(text = "SORT BY", pal = pal)
        for (mode in SortMode.entries) {
            MenuCheckItem(
                label = mode.label,
                checked = prefs.sortMode == mode,
                pal = pal,
                onClick = {
                    onDismiss()
                    onSetSort(mode)
                }
            )
        }
        HorizontalDivider(color = pal.border)
        MenuCheckItem(
            label = "Alert me on changes",
            checked = prefs.alertsEnabled,
            pal = pal,
            onClick = {
                onDismiss()
                onSetAlertsEnabled(!prefs.alertsEnabled)
            }
        )
    }
}

@Composable
private fun MenuSectionLabel(text: String, pal: Palette) {
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = pal.textMuted,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp)
    )
}

/** Menu row that marks itself with a ✓ when it is the active choice. */
@Composable
private fun MenuCheckItem(
    label: String,
    checked: Boolean,
    pal: Palette,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                fontSize = 13.5.sp,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        trailingIcon = {
            if (checked) {
                Text(text = "✓", fontSize = 13.sp, color = pal.accent)
            }
        },
        onClick = onClick
    )
}

/**
 * The line under the title. Freshness comes first, then any remembered choice
 * that is currently hiding rows - a filter left on "Down only" is otherwise
 * indistinguishable from a healthy network.
 */
private fun subtitleFor(uiState: DashboardUiState, prefs: UiPrefs, nowMs: Long): String {
    val parts = mutableListOf<String>()
    parts += when {
        uiState.lastUpdatedMs > 0L -> "Updated ${relativeTime(uiState.lastUpdatedMs, nowMs)}"
        uiState.isLoading -> "Connecting…"
        else -> "Not updated yet"
    }
    if (prefs.statusFilter != StatusFilter.ALL) parts += prefs.statusFilter.label
    if (prefs.sortMode != SortMode.NAME) parts += prefs.sortMode.label
    if (!prefs.alertsEnabled) parts += "Alerts off"
    return parts.joinToString("  ·  ")
}

/** Text for the share/copy actions, stamped with the snapshot's own time. */
private fun statusReport(uiState: DashboardUiState, nowMs: Long): String =
    buildStatusReport(
        branches = uiState.branches,
        totalUp = uiState.totalUp,
        totalDown = uiState.totalDown,
        totalUnknown = uiState.totalUnknown,
        generatedAtMs = if (uiState.lastUpdatedMs > 0L) uiState.lastUpdatedMs else nowMs
    )

/**
 * Shown when the desktop app has stopped publishing or was closed. The host
 * statuses under it are whatever the desktop last sent, not live.
 */
@Composable
private fun DesktopBanner(uiState: DashboardUiState, nowMs: Long, pal: Palette) {
    val closed = uiState.desktop == DesktopState.STOPPED
    val heard = if (uiState.desktopLastHeardMs > 0L) relativeTime(uiState.desktopLastHeardMs, nowMs) else "never"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(pal.downSoft, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(8.dp).background(pal.down, CircleShape))
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (closed) "Desktop app is closed" else "Desktop app stopped reporting",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Host status may be out of date. Last heard from it $heard.",
                fontSize = 11.5.sp,
                color = pal.textMuted
            )
        }
    }
}
