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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.networkmonitor.companion.ui.theme.LocalPalette
import com.networkmonitor.companion.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * The History screen, opened from the dashboard's hamburger menu. Shows the
 * up/down-over-time overview chart plus a searchable, filterable log of
 * individual host status changes, reconstructed from the desktop's Firebase
 * history/events. The three controls narrow the log only - the chart stays a
 * whole-network overview, because that is the thing you compare the log to.
 *
 * [initialQuery] lets the dashboard's host sheet jump straight here with one
 * host pre-searched, which is the cheapest possible "show me only this host"
 * without a second data path.
 */
@Composable
fun HistoryScreen(
    uiState: DashboardUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    initialQuery: String = ""
) {
    val pal = LocalPalette.current
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var statusFilter by remember { mutableStateOf(StatusFilter.ALL) }
    var range by remember { mutableStateOf(TimeRange.ALL) }

    // Same half-minute clock the dashboard runs, for the same reason: every
    // "2 min ago" on screen should agree with every other one.
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val entries = uiState.historyEntries
    val q = query.trim()
    // Keyed on the cut-off rather than on (range, nowMs): the cut-off is the
    // only thing the filter takes from those two, and for the default "All"
    // range it is a constant 0 - so the half-minute tick no longer re-filters
    // the entire log for a view that can't have changed.
    val cutoff = range.cutoffMs(nowMs)
    val filtered = remember(entries, q, statusFilter, cutoff) {
        entries.filter { entry ->
            (q.isEmpty() ||
                entry.hostName.contains(q, ignoreCase = true) ||
                entry.target.contains(q, ignoreCase = true)) &&
                statusFilter.accepts(entry.toCategory) &&
                // An entry with no usable timestamp is kept rather than hidden -
                // it is still a real flip, just one we can't place in time.
                (entry.atMs <= 0L || entry.atMs >= cutoff)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top bar: back arrow + title + refresh.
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
                    HistoryGlyphButton(glyph = "←", onClick = onBack)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "History",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HistoryGlyphButton(glyph = "↻", onClick = onRefresh)
            }
            Text(
                text = when {
                    entries.isEmpty() -> "Status change log"
                    filtered.size == entries.size -> "${entries.size} status changes"
                    else -> "${filtered.size} of ${entries.size} status changes"
                },
                fontSize = 11.sp,
                color = pal.textMuted,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        // Search bar.
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text("Search host or IP") },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    HistoryGlyphButton(glyph = "✕", onClick = { query = "" })
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
        )

        // Two rows of pills: which flips to show, and how far back to look.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (filter in StatusFilter.entries) {
                FilterPill(
                    label = filter.historyLabel,
                    selected = statusFilter == filter,
                    pal = pal,
                    onClick = { statusFilter = filter }
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Last", fontSize = 11.5.sp, color = pal.textMuted)
            for (option in TimeRange.entries) {
                FilterPill(
                    label = option.label,
                    selected = range == option,
                    pal = pal,
                    onClick = { range = option }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = pal.card),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Up over time",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pal.textMuted,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        UptimeHistoryChart(
                            history = uiState.history,
                            palette = pal,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(UptimeHistoryChartHeight)
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    // "All time" adds no phrase, so the sentence doesn't read
                    // "in the last all".
                    val window = if (range == TimeRange.ALL) "" else " in the last ${range.label}"
                    Text(
                        text = when {
                            entries.isEmpty() ->
                                "No history yet. In the desktop app's Remote Access tab, click \"Upload All History\" to publish the change log."
                            q.isNotEmpty() -> "No changes match \"$query\"."
                            statusFilter == StatusFilter.DOWN -> "Nothing went down$window."
                            statusFilter == StatusFilter.UP -> "Nothing came back up$window."
                            else -> "No changes$window."
                        },
                        color = pal.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp)
                    )
                }
            } else {
                // Keyed on the same host+time+state triple the repository
                // de-duplicates on, so it is unique within the list. Without a
                // key, every new event or filter change rebuilds every visible
                // row instead of moving the ones that already exist.
                items(
                    items = filtered,
                    key = { entry -> entry.target + "|" + entry.atMs + "|" + entry.to }
                ) { entry ->
                    HistoryEntryRow(entry = entry, nowMs = nowMs, pal = pal)
                }
            }
        }
    }
}

/**
 * Hand-rolled selectable pill. Material's FilterChip would do this, but it is
 * still an experimental API in this Compose version and the project can't be
 * compiled here to check, so a Box with a background is the safe equivalent.
 */
@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    pal: Palette,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) pal.accent else pal.surfaceAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) pal.accentText else pal.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun HistoryGlyphButton(glyph: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, fontSize = 17.sp)
    }
}

@Composable
private fun HistoryEntryRow(entry: HistoryEntry, nowMs: Long, pal: Palette) {
    val (dotColor, toText) = when (entry.toCategory) {
        StatusCategory.UP -> pal.up to "UP"
        StatusCategory.DOWN -> pal.down to "DOWN"
        StatusCategory.UNKNOWN -> pal.unknown to entry.to.ifBlank { "?" }
    }
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = pal.card),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(10.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.hostName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.target,
                    fontSize = 11.5.sp,
                    color = pal.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${entry.from} → $toText",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = dotColor
                )
                // "4 min ago" answers "is this still happening?" faster than a
                // clock time does; the exact stamp stays on the line below.
                Text(
                    text = if (entry.atMs > 0L) relativeTime(entry.atMs, nowMs) else entry.timeLabel,
                    fontSize = 11.sp,
                    color = pal.textMuted,
                    maxLines = 1
                )
                if (entry.atMs > 0L) {
                    Text(
                        text = entry.timeLabel,
                        fontSize = 10.sp,
                        color = pal.textMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
