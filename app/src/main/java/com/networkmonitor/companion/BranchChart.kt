package com.networkmonitor.companion

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.networkmonitor.companion.ui.theme.Palette
import kotlin.math.max

// Layout constants lifted straight from BranchStatusChartWidget::paintEvent
// (branchstatuschartwidget.cpp) - Qt device pixels become dp here, which is
// the closest honest translation.
private val LEGEND_Y = 8.dp
private val LEGEND_DOT = 10.dp
private val LEGEND_BAND_HEIGHT = 34.dp
private val LABEL_HEIGHT = 40.dp
private val BAR_SPACING = 16.dp
private val IDEAL_BAR_WIDTH = 64.dp
private val MIN_BAR_WIDTH = 20.dp

/** setMinimumHeight(260) in the widget's constructor. */
val BranchChartHeight = 260.dp

/**
 * The Reports tab's branch chart, on the phone: one stacked bar per
 * top-level branch showing how many of its hosts are currently Up / Down /
 * never-checked, counts labelled on each segment, branch name and total
 * underneath. A direct port of BranchStatusChartWidget - hand-drawn on a
 * Canvas for the same reasons the desktop hand-paints it: it stays in step
 * with the app's own up/down colours, follows a light/dark flip, and adds no
 * charting dependency.
 *
 * The one deliberate departure: where the desktop squeezes bars down to
 * MIN_BAR_WIDTH and lets them crowd, a phone runs out of width far sooner,
 * so past that point the chart scrolls sideways instead.
 */
@Composable
fun BranchStatusChart(
    branches: List<BranchGroup>,
    palette: Palette,
    modifier: Modifier = Modifier
) {
    // Every string on this chart is re-measured on every frame, and a text
    // layout is not cheap. The measurer keeps an LRU of results, but its default
    // holds only 8 - and one pass over six branches asks for ~34 distinct
    // measurements (3 legend + summary + up to 3 counts, a name and a total per
    // bar), so the cache thrashed and effectively never hit. Sized to cover a
    // realistic chart instead.
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val scrollState = rememberScrollState()

    // The widget scales its fonts off the app's 10pt base (theme.cpp) by
    // 0.92 / 0.88 / 0.82; these are those ratios against a 13sp base.
    // Held across recompositions so the measurer's cache keys stay identical.
    val legendStyle = remember(palette) { TextStyle(fontSize = 12.sp, color = palette.textMuted) }
    val nameStyle = remember(palette) { TextStyle(fontSize = 11.5.sp, color = palette.text) }
    val totalStyle = remember(palette) { TextStyle(fontSize = 11.5.sp, color = palette.textMuted) }
    val countStyle = remember(palette) {
        TextStyle(
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = palette.card
        )
    }
    val emptyStyle = remember(palette) { TextStyle(fontSize = 13.5.sp, color = palette.textMuted) }

    BoxWithConstraints(modifier) {
        val n = branches.size
        val available = maxWidth - 16.dp
        val idealTotal = IDEAL_BAR_WIDTH * n + BAR_SPACING * (n - 1).coerceAtLeast(0)
        val squeezed = n > 0 && idealTotal > available

        val barWidth = when {
            n == 0 -> IDEAL_BAR_WIDTH
            !squeezed -> IDEAL_BAR_WIDTH
            else -> maxOf(MIN_BAR_WIDTH, (available - BAR_SPACING * (n - 1)) / n)
        }

        val needed = barWidth * n + BAR_SPACING * (n - 1).coerceAtLeast(0) + 16.dp
        val canvasWidth = maxOf(needed, maxWidth)
        val scrolls = canvasWidth > maxWidth

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (scrolls) Modifier.horizontalScroll(scrollState) else Modifier)
        ) {
            Canvas(modifier = Modifier.width(canvasWidth).fillMaxHeight()) {
                drawBranchChart(
                    branches = branches,
                    p = palette,
                    measurer = measurer,
                    legendStyle = legendStyle,
                    nameStyle = nameStyle,
                    totalStyle = totalStyle,
                    countStyle = countStyle,
                    emptyStyle = emptyStyle,
                    barWidth = barWidth,
                    squeezed = squeezed || scrolls
                )
            }
        }
    }
}

private fun DrawScope.drawBranchChart(
    branches: List<BranchGroup>,
    p: Palette,
    measurer: TextMeasurer,
    legendStyle: TextStyle,
    nameStyle: TextStyle,
    totalStyle: TextStyle,
    countStyle: TextStyle,
    emptyStyle: TextStyle,
    barWidth: Dp,
    squeezed: Boolean
) {
    // ---- legend + summary row ------------------------------------------
    val legendY = LEGEND_Y.toPx()
    val dotSize = LEGEND_DOT.toPx()
    var legendX = 4.dp.toPx()
    var legendBottom = legendY

    fun drawSwatch(color: Color, label: String) {
        drawCircle(
            color = color,
            radius = dotSize / 2f,
            center = Offset(legendX + dotSize / 2f, legendY + 3.dp.toPx() + dotSize / 2f)
        )
        legendX += dotSize + 6.dp.toPx()

        val laid = measurer.measure(label, legendStyle)
        drawText(laid, topLeft = Offset(legendX, legendY))
        legendBottom = max(legendBottom, legendY + laid.size.height)
        legendX += laid.size.width + 18.dp.toPx()
    }

    drawSwatch(p.up, "Active")
    drawSwatch(p.down, "Inactive")
    drawSwatch(p.textMuted, "Unknown")

    if (branches.isNotEmpty()) {
        val devices = branches.sumOf { it.total }
        val summary = "${branches.size} branch${if (branches.size == 1) "" else "es"} • " +
            "$devices device${if (devices == 1) "" else "s"} total"
        val laid = measurer.measure(summary, legendStyle)
        val rightX = size.width - 8.dp.toPx() - laid.size.width

        // The desktop right-aligns this on the legend row. A phone is narrow
        // enough that it would land on top of the swatches, so it drops to
        // its own line when it no longer fits beside them.
        if (rightX > legendX) {
            drawText(laid, topLeft = Offset(rightX, legendY))
        } else {
            drawText(laid, topLeft = Offset(4.dp.toPx(), legendBottom + 2.dp.toPx()))
        }
    }

    // ---- empty state ----------------------------------------------------
    if (branches.isEmpty()) {
        val laid = measurer.measure(
            "No hosts published yet.",
            emptyStyle,
            constraints = Constraints(
                maxWidth = (size.width - 32.dp.toPx()).toInt().coerceAtLeast(1)
            )
        )
        drawText(
            laid,
            topLeft = Offset(
                (size.width - laid.size.width) / 2f,
                (size.height - laid.size.height) / 2f
            )
        )
        return
    }

    // ---- layout ---------------------------------------------------------
    val chartTop = LEGEND_BAND_HEIGHT.toPx() + 10.dp.toPx()
    val chartBottom = size.height - LABEL_HEIGHT.toPx()
    if (chartBottom <= chartTop + 10.dp.toPx()) return // too small to mean anything

    val chartHeight = chartBottom - chartTop
    val n = branches.size

    var maxTotal = 1
    for (b in branches) maxTotal = max(maxTotal, b.total)

    val spacing = BAR_SPACING.toPx()
    val bar = barWidth.toPx()
    val startX = if (squeezed) 8.dp.toPx() else (size.width - (bar * n + spacing * (n - 1))) / 2f

    // Baseline
    drawLine(
        color = p.border,
        start = Offset(4.dp.toPx(), chartBottom),
        end = Offset(size.width - 4.dp.toPx(), chartBottom),
        strokeWidth = 1.dp.toPx()
    )

    for (i in branches.indices) {
        val b = branches[i]
        val x = startX + i * (bar + spacing)

        // Stacked bottom-to-top: up, then down, then never-checked.
        val segments = listOf(
            Triple(chartHeight * b.upCount / maxTotal, p.up, b.upCount),
            Triple(chartHeight * b.downCount / maxTotal, p.down, b.downCount),
            Triple(chartHeight * b.unknownCount / maxTotal, p.textMuted, b.unknownCount)
        )

        var yCursor = chartBottom
        for ((segHeight, segColor, segCount) in segments) {
            if (segHeight < 0.5f) continue

            drawRoundRect(
                color = segColor,
                topLeft = Offset(x, yCursor - segHeight),
                size = Size(bar, segHeight),
                cornerRadius = CornerRadius(3.dp.toPx())
            )

            if (segCount > 0) {
                val laid = measurer.measure(segCount.toString(), countStyle)
                if (segHeight >= laid.size.height + 2f && laid.size.width <= bar) {
                    drawText(
                        laid,
                        topLeft = Offset(
                            x + (bar - laid.size.width) / 2f,
                            yCursor - segHeight + (segHeight - laid.size.height) / 2f
                        )
                    )
                }
            }

            yCursor -= (segHeight + 1.dp.toPx())
        }

        // Can't normally happen - a branch is only here because it has hosts -
        // but keep the bar area visibly outlined rather than drawing nothing.
        if (b.total == 0) {
            drawRoundRect(
                color = p.border,
                topLeft = Offset(x, chartBottom - 6.dp.toPx()),
                size = Size(bar, 6.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx()),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
                )
            )
        }

        // Branch name + total, under the bar.
        val slotLeft = x - spacing / 2f
        val slotWidth = bar + spacing
        val textBudget = (slotWidth - 4.dp.toPx()).toInt().coerceAtLeast(1)

        val nameLaid = measurer.measure(
            b.name,
            nameStyle,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            constraints = Constraints(maxWidth = textBudget)
        )
        drawText(
            nameLaid,
            topLeft = Offset(
                slotLeft + (slotWidth - nameLaid.size.width) / 2f,
                chartBottom + 6.dp.toPx()
            )
        )

        val totalLaid = measurer.measure(
            "${b.total} total",
            totalStyle,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            constraints = Constraints(maxWidth = textBudget)
        )
        drawText(
            totalLaid,
            topLeft = Offset(
                slotLeft + (slotWidth - totalLaid.size.width) / 2f,
                chartBottom + 6.dp.toPx() + nameLaid.size.height + 2.dp.toPx()
            )
        )
    }

}
