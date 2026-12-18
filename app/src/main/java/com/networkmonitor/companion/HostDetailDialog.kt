package com.networkmonitor.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.networkmonitor.companion.ui.theme.LocalPalette
import com.networkmonitor.companion.ui.theme.Palette

/**
 * Everything the desktop shows in a host's row, on one sheet: address, check
 * type, where it sits in the branch tree, latency, uptime, how long it has been
 * in its current state, and its own recent UP/DOWN flips pulled out of the
 * shared change log. [onViewHistory] hands the host's address to the History
 * screen as a search term, which is the cheapest possible "show me only this
 * host" without a second data path.
 */
@Composable
fun HostDetailDialog(
    host: HostStatus,
    changes: List<HistoryEntry>,
    isFavourite: Boolean,
    nowMs: Long,
    onToggleFavourite: () -> Unit,
    onViewHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    val pal = LocalPalette.current
    val (dotColor, statusText) = when (host.statusCategory) {
        StatusCategory.UP -> pal.up to "Active"
        StatusCategory.DOWN -> pal.down to "Inactive"
        StatusCategory.UNKNOWN -> pal.unknown to "Unknown"
    }

    // Prefer a published epoch stamp; fall back to the newest flip we know of,
    // since the change log is sorted newest-first.
    val sinceMs = host.lastChangeMs.takeIf { it > 0L } ?: changes.firstOrNull()?.atMs ?: 0L
    val stateLabel = when (host.statusCategory) {
        StatusCategory.UP -> "Up for"
        StatusCategory.DOWN -> "Down for"
        StatusCategory.UNKNOWN -> "Known for"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(10.dp).background(dotColor, CircleShape))
                Spacer(Modifier.width(9.dp))
                Text(
                    text = host.name,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            if (host.statusCategory == StatusCategory.DOWN) pal.downSoft
                            else if (host.statusCategory == StatusCategory.UP) pal.upSoft
                            else pal.unknownSoft,
                            RoundedCornerShape(999.dp)
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(statusText, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = dotColor)
                }
                Spacer(Modifier.height(12.dp))

                DetailRow("Address", host.target, pal)
                if (host.type.isNotBlank()) DetailRow("Check type", host.type, pal)
                if (host.group.isNotBlank()) DetailRow("Branch path", host.group, pal)
                else if (host.branch.isNotBlank()) DetailRow("Branch", host.branch, pal)
                DetailRow("Response time", host.responseTime, pal)
                DetailRow("Uptime", host.uptime, pal)
                if (sinceMs > 0L) {
                    DetailRow(stateLabel, elapsedLabel(sinceMs, nowMs), pal)
                    DetailRow("Changed at", absoluteTime(sinceMs), pal)
                } else if (host.lastChange.isNotBlank() && host.lastChange != "--") {
                    DetailRow("Last change", host.lastChange, pal)
                }

                Spacer(Modifier.height(6.dp))
                PinRow(isFavourite = isFavourite, pal = pal, onClick = onToggleFavourite)

                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))

                Text(
                    text = "Recent changes",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = pal.textMuted
                )
                Spacer(Modifier.height(6.dp))
                if (changes.isEmpty()) {
                    Text(
                        text = "No recorded flips for this host yet.",
                        fontSize = 12.sp,
                        color = pal.textMuted
                    )
                } else {
                    for (entry in changes.take(6)) {
                        ChangeLine(entry = entry, nowMs = nowMs, pal = pal)
                    }
                    if (changes.size > 6) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "+${changes.size - 6} older",
                            fontSize = 11.5.sp,
                            color = pal.textMuted
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = onViewHistory) { Text("View history") } }
    )
}

@Composable
private fun DetailRow(label: String, value: String, pal: Palette) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.5.sp, color = pal.textMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value.ifBlank { "--" },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

/** The pin toggle lives in the body because an AlertDialog only has room for
 *  two buttons, and "Close"/"View history" are the two people reach for. */
@Composable
private fun PinRow(isFavourite: Boolean, pal: Palette, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(pal.surfaceAlt, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (isFavourite) "★" else "☆", fontSize = 15.sp, color = pal.warn)
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (isFavourite) "Pinned to top - tap to unpin" else "Pin to top of dashboard",
            fontSize = 12.5.sp
        )
    }
}

@Composable
private fun ChangeLine(entry: HistoryEntry, nowMs: Long, pal: Palette) {
    val colour = when (entry.toCategory) {
        StatusCategory.UP -> pal.up
        StatusCategory.DOWN -> pal.down
        StatusCategory.UNKNOWN -> pal.unknown
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(7.dp).background(colour, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(
            text = "${entry.from} → ${entry.to.ifBlank { "?" }}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colour
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = relativeTime(entry.atMs, nowMs),
            fontSize = 11.5.sp,
            color = pal.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
