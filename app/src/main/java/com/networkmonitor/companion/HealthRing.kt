package com.networkmonitor.companion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.networkmonitor.companion.ui.theme.Palette
import kotlin.math.min

/** Matches the three summary stat cards next to it. */
val HealthRingSize = 104.dp

/**
 * Overall network health as one number: the share of *checked* hosts that are
 * currently up, drawn as a ring with the percentage in the middle. Hosts that
 * have never been checked are shown as a grey slice but kept out of the
 * percentage, because counting a host that was never probed as "down" would
 * make a fresh start of the desktop app look like an outage.
 *
 * Hand-drawn on a Canvas for the same reasons the other two charts are: it
 * follows the app's own up/down colours and adds no charting dependency.
 */
@Composable
fun HealthRing(
    up: Int,
    down: Int,
    unknown: Int,
    palette: Palette,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()
    val checked = up + down
    val pct = if (checked <= 0) null else (up * 100f) / checked

    val bigStyle = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        color = when {
            pct == null -> palette.textMuted
            down == 0 -> palette.up
            pct < 50f -> palette.down
            else -> palette.warn
        }
    )
    val subStyle = TextStyle(fontSize = 10.sp, color = palette.textMuted)

    Canvas(modifier = modifier.fillMaxSize()) {
        drawHealthRing(
            up = up,
            down = down,
            unknown = unknown,
            pct = pct,
            p = palette,
            measurer = measurer,
            bigStyle = bigStyle,
            subStyle = subStyle
        )
    }
}

private fun DrawScope.drawHealthRing(
    up: Int,
    down: Int,
    unknown: Int,
    pct: Float?,
    p: Palette,
    measurer: TextMeasurer,
    bigStyle: TextStyle,
    subStyle: TextStyle
) {
    val stroke = 11.dp.toPx()
    val diameter = min(size.width, size.height) - stroke
    if (diameter <= 0f) return
    val topLeft = Offset(
        (size.width - diameter) / 2f,
        (size.height - diameter) / 2f
    )
    val arcSize = Size(diameter, diameter)
    val style = Stroke(width = stroke, cap = StrokeCap.Butt)

    // Track first, so a single-slice ring still reads as a ring.
    drawArc(
        color = p.surfaceAlt,
        startAngle = 0f,
        sweepAngle = 360f,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = style
    )

    val total = up + down + unknown
    if (total > 0) {
        // Start at 12 o'clock and go clockwise: up, then down, then unchecked.
        var angle = -90f
        val segments = listOf(up to p.up, down to p.down, unknown to p.unknown)
        for ((count, colour) in segments) {
            if (count <= 0) continue
            val sweep = 360f * count / total
            drawArc(
                color = colour,
                startAngle = angle,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = style
            )
            angle += sweep
        }
    }

    val bigText = if (pct == null) "--" else "${roundPct(pct)}%"
    val big = measurer.measure(bigText, bigStyle)
    val sub = measurer.measure(if (total == 0) "no hosts" else "up", subStyle)
    val blockHeight = big.size.height + sub.size.height
    val topY = (size.height - blockHeight) / 2f
    drawText(big, topLeft = Offset((size.width - big.size.width) / 2f, topY))
    drawText(
        sub,
        topLeft = Offset((size.width - sub.size.width) / 2f, topY + big.size.height)
    )
}

/** 99.6 -> "99.6", 100.0 -> "100" - no trailing ".0" on a healthy network. */
private fun roundPct(pct: Float): String {
    val rounded = Math.round(pct * 10f) / 10.0
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
}

/** The ring's legend, laid out beside it inside the same card. */
@Composable
fun HealthRingLegend(
    up: Int,
    down: Int,
    unknown: Int,
    palette: Palette,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LegendRow("Active", up, palette.up, palette)
        LegendRow("Inactive", down, palette.down, palette)
        if (unknown > 0) LegendRow("Unknown", unknown, palette.unknown, palette)
    }
}

@Composable
private fun LegendRow(label: String, count: Int, colour: Color, palette: Palette) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).background(colour, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text("$count", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colour)
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 12.sp, color = palette.textMuted)
    }
}
