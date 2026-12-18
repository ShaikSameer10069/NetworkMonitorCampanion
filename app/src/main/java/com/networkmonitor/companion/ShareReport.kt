package com.networkmonitor.companion

import android.content.Context
import android.content.Intent

/**
 * Turns the live dashboard into plain text someone can paste into WhatsApp or
 * a ticket. Down hosts come first and are listed individually - that is the
 * part anyone receiving this actually needs - then a one-line-per-branch
 * summary, so a 200-host network still fits in a message.
 */
fun buildStatusReport(
    branches: List<BranchGroup>,
    totalUp: Int,
    totalDown: Int,
    totalUnknown: Int,
    generatedAtMs: Long
): String {
    val sb = StringBuilder()
    sb.append("Network Monitor - ").append(absoluteTime(generatedAtMs)).append('\n')
    sb.append("Active ").append(totalUp)
        .append(" | Inactive ").append(totalDown)
        .append(" | Unknown ").append(totalUnknown).append('\n')

    val down = branches.flatMap { b -> b.hosts.map { b.name to it } }
        .filter { (_, h) -> h.statusCategory == StatusCategory.DOWN }

    if (down.isEmpty()) {
        sb.append("\nNothing is down right now.\n")
    } else {
        sb.append("\nDOWN (").append(down.size).append("):\n")
        for ((branchName, h) in down) {
            sb.append("  - ").append(h.name).append(" (").append(h.target).append(")")
            if (branchName.isNotBlank()) sb.append(" - ").append(branchName)
            if (h.lastChange.isNotBlank() && h.lastChange != "--") {
                sb.append(", since ").append(h.lastChange)
            }
            sb.append('\n')
        }
    }

    if (branches.isNotEmpty()) {
        sb.append("\nBy branch:\n")
        for (b in branches) {
            sb.append("  ").append(b.name).append(": ")
                .append(b.upCount).append(" up")
            if (b.downCount > 0) sb.append(", ").append(b.downCount).append(" down")
            if (b.unknownCount > 0) sb.append(", ").append(b.unknownCount).append(" unknown")
            sb.append('\n')
        }
    }
    return sb.toString()
}

/**
 * Hands [text] to whatever the person wants to send it with. Wrapped in
 * runCatching because a device with no activity able to handle ACTION_SEND
 * would otherwise take the app down with an ActivityNotFoundException.
 */
fun shareText(context: Context, text: String, subject: String = "Network Monitor status") {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, subject))
    }
}
