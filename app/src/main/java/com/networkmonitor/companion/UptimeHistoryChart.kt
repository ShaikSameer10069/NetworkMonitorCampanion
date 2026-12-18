package com.networkmonitor.companion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.networkmonitor.companion.ui.theme.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/** Matches the branch chart's minimum height so the two cards sit evenly. */
val UptimeHistoryChartHeight = 200.dp

/**
 * The parts of the chart that depend only on the data, worked out once when the
 * data changes instead of on every frame. A draw scope runs per frame, and this
 * one was scanning the series three times and building a [SimpleDateFormat]
 * (which parses its pattern and loads locale data) each time round.
 */
private class UptimeChartData(
    val maxY: Int,
    val hasDown: Boolean,
    val firstStamp: String,
    val lastStamp: String
)

private fun uptimeChartDataOf(history: List<UptimePoint>): UptimeChartData {
    var maxY = 1
    var hasDown = false
    for (pt in history) {
        maxY = max(maxY, max(pt.total, pt.up))
        if (pt.down > 0) hasDown = true
    }
    val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
    return UptimeChartData(
        maxY = maxY,
        hasDown = hasDown,
        firstStamp = fmt.format(Date(history.first().timestampMillis)),
        lastStamp = fmt.format(Date(history.last().timestampMillis))
    )
}

/**
 * A hand-drawn line/area chart of how many hosts were Up (and Down) over
 * time, from the "history" snapshots the desktop app publishes to Firebase.
 * Same no-charting-dependency, theme-following, Canvas approach as
 * [BranchStatusChart] - green Up line with a soft fill under it, a thin red
 * Down line on top, and a faint dashed line marking total-hosts capacity.
 */
@Composable
fun UptimeHistoryChart(
    history: List<UptimePoint>,
    palette: Palette,
    modifier: Modifier = Modifier
) {
    val measurer = rememberTextMeasurer()

    // Same reason as the branch chart: identical style instances across frames
    // keep the measurer's layout cache hitting instead of re-laying out text.
    val titleStyle = remember(palette) { TextStyle(fontSize = 12.sp, color = palette.textMuted) }
    val axisStyle = remember(palette) { TextStyle(fontSize = 10.sp, color = palette.textMuted) }
    val emptyStyle = remember(palette) { TextStyle(fontSize = 13.sp, color = palette.textMuted) }

    val data = remember(history) {
        if (history.size < 2) null else uptimeChartDataOf(history)
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        drawUptimeHistory(
            history = history,
            data = data,
            p = palette,
            measurer = measurer,
            titleStyle = titleStyle,
            axisStyle = axisStyle,
            emptyStyle = emptyStyle
        )
    }
}

private fun DrawScope.drawUptimeHistory(
    history: List<UptimePoint>,
    data: UptimeChartData?,
    p: Palette,
    measurer: TextMeasurer,
    titleStyle: TextStyle,
    axisStyle: TextStyle,
    emptyStyle: TextStyle
) {
    val padL = 8.dp.toPx()
    val padR = 8.dp.toPx()
    val padTop = 8.dp.toPx()
    val axisBand = 18.dp.toPx()

    // Title / legend row.
    val title = measurer.measure("Up over time", titleStyle)
    drawText(title, topLeft = Offset(padL, padTop))

    // Not enough to draw a line? Say so, the same way the bar chart does.
    if (data == null || history.size < 2) {
        val laid = measurer.measure("Not enough history yet - check back after a few updates.", emptyStyle)
        drawText(
            laid,
            topLeft = Offset(
                (size.width - laid.size.width) / 2f,
                (size.height - laid.size.height) / 2f
            )
        )
        return
    }

    val chartTop = padTop + title.size.height + 8.dp.toPx()
    val chartBottom = size.height - axisBand
    val chartLeft = padL
    val chartRight = size.width - padR
    val chartWidth = chartRight - chartLeft
    val chartHeight = chartBottom - chartTop
    if (chartHeight <= 10.dp.toPx() || chartWidth <= 10.dp.toPx()) return

    val n = history.size
    val maxY = data.maxY
    val maxYf = maxY.toFloat()

    fun xAt(i: Int): Float = chartLeft + chartWidth * i / (n - 1)
    fun yAt(value: Int): Float = chartBottom - (value / maxYf) * chartHeight

    // Baseline.
    drawLine(
        color = p.border,
        start = Offset(chartLeft, chartBottom),
        end = Offset(chartRight, chartBottom),
        strokeWidth = 1.dp.toPx()
    )

    // Faint dashed capacity line at the highest total seen.
    val capY = yAt(maxY)
    drawLine(
        color = p.border,
        start = Offset(chartLeft, capY),
        end = Offset(chartRight, capY),
        strokeWidth = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f))
    )

    // Filled area under the Up line.
    val area = Path().apply {
        moveTo(xAt(0), chartBottom)
        for (i in 0 until n) lineTo(xAt(i), yAt(history[i].up))
        lineTo(xAt(n - 1), chartBottom)
        close()
    }
    drawPath(area, color = p.upSoft)

    // Up line.
    val upLine = Path().apply {
        moveTo(xAt(0), yAt(history[0].up))
        for (i in 1 until n) lineTo(xAt(i), yAt(history[i].up))
    }
    drawPath(upLine, color = p.up, style = Stroke(width = 2.dp.toPx()))

    // Down line (thin, on top) - only if anything was ever down, to avoid a
    // flat red line pinned to the baseline cluttering a healthy chart.
    if (data.hasDown) {
        val downLine = Path().apply {
            moveTo(xAt(0), yAt(history[0].down))
            for (i in 1 until n) lineTo(xAt(i), yAt(history[i].down))
        }
        drawPath(downLine, color = p.down, style = Stroke(width = 1.5.dp.toPx()))
    }

    // X-axis time labels: first and last timestamp. Includes the date because
    // the transition log can span several days, not just one session. Both
    // strings were formatted once in [uptimeChartDataOf].
    val firstLabel = measurer.measure(data.firstStamp, axisStyle)
    val lastLabel = measurer.measure(data.lastStamp, axisStyle)
    val labelY = chartBottom + 3.dp.toPx()
    drawText(firstLabel, topLeft = Offset(chartLeft, labelY))
    drawText(lastLabel, topLeft = Offset(chartRight - lastLabel.size.width, labelY))

    // Peak-count label at the capacity line.
    val peak = measurer.measure(maxY.toString(), axisStyle)
    drawText(peak, topLeft = Offset(chartRight - peak.size.width, capY - peak.size.height - 1.dp.toPx()))
}
