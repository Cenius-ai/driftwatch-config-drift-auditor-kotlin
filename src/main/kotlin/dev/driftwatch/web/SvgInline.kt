package dev.driftwatch.web

import dev.driftwatch.model.TrendData
import kotlinx.html.FlowContent
import kotlinx.html.HTMLTag
import kotlinx.html.HtmlTagMarker
import kotlinx.html.Tag
import kotlinx.html.figcaption
import kotlinx.html.figure
import kotlinx.html.p
import kotlinx.html.visit

private const val SVG_NAMESPACE = "http://www.w3.org/2000/svg"

/**
 * Emits a real SVG element node.
 *
 * kotlinx.html has no generated builders for SVG child elements, so this constructs the tag with
 * its attribute map and visits it like any generated tag would. Attributes are passed to the
 * writer (escaped) and text children go through `unaryPlus`, so nothing bypasses output encoding —
 * there is no `unsafe { }` anywhere in this project.
 */
@HtmlTagMarker
fun Tag.svgElement(
    name: String,
    attributes: Map<String, String> = emptyMap(),
    selfClosing: Boolean = false,
    block: Tag.() -> Unit = {},
) {
    HTMLTag(
        tagName = name,
        consumer = consumer,
        initialAttributes = attributes,
        namespace = SVG_NAMESPACE,
        inlineTag = false,
        emptyTag = selfClosing,
    ).visit(block)
}

/**
 * Inline SVG line chart of the drift counts per host group across recent audit runs.
 *
 * Chart colours are fixed hex values from the committed palette (no `oklch()`, no CSS variables) so
 * the series render identically in every engine, and every point also appears in the adjacent
 * legend, so the chart is never the only place the data lives.
 */
@HtmlTagMarker
fun FlowContent.trendChart(
    trend: TrendData,
    caption: String,
    accessibleLabel: String,
    width: Int = 720,
    height: Int = 220,
) {
    figure(classes = "chart-figure") {
        if (trend.runs.isEmpty() || trend.series.isEmpty()) {
            p(classes = "note") { +"No completed audit runs yet — run the audit to start the trend." }
            return@figure
        }

        val padLeft = 46.0
        val padRight = 18.0
        val padTop = 16.0
        val padBottom = 34.0
        val plotWidth = width - padLeft - padRight
        val plotHeight = height - padTop - padBottom
        val maxValue = niceCeiling(trend.maxCount)
        val runs = trend.runs
        val step = if (runs.size > 1) plotWidth / (runs.size - 1) else 0.0

        fun x(index: Int): Double = if (runs.size == 1) padLeft + plotWidth / 2 else padLeft + index * step
        fun y(value: Int): Double = padTop + plotHeight - (value.toDouble() / maxValue) * plotHeight

        svgElement(
            name = "svg",
            attributes = mapOf(
                "viewBox" to "0 0 $width $height",
                "role" to "img",
                "aria-label" to accessibleLabel,
                "class" to "chart",
                "preserveAspectRatio" to "xMidYMid meet",
            ),
        ) {
            svgElement(
                "rect",
                mapOf("x" to "0", "y" to "0", "width" to width.toString(), "height" to height.toString(), "fill" to "#fcffff"),
                selfClosing = true,
            )

            // Horizontal gridlines with the value labels on the left.
            for (tick in 0..2) {
                val value = maxValue * tick / 2
                val tickY = y(value)
                svgElement(
                    "line",
                    mapOf(
                        "x1" to padLeft.toString(),
                        "y1" to tickY.toString(),
                        "x2" to (width - padRight).toString(),
                        "y2" to tickY.toString(),
                        "stroke" to "#d9dfe4",
                        "stroke-width" to "1",
                    ),
                    selfClosing = true,
                )
                svgElement(
                    "text",
                    mapOf(
                        "x" to (padLeft - 10).toString(),
                        "y" to (tickY + 4).toString(),
                        "text-anchor" to "end",
                        "font-family" to "ui-monospace, monospace",
                        "font-size" to "11",
                        "fill" to "#5a656e",
                    ),
                ) {
                    +value.toString()
                }
            }

            runs.forEachIndexed { index, run ->
                svgElement(
                    "text",
                    mapOf(
                        "x" to x(index).toString(),
                        "y" to (height - 12).toString(),
                        "text-anchor" to "middle",
                        "font-family" to "ui-monospace, monospace",
                        "font-size" to "11",
                        "fill" to "#5a656e",
                    ),
                ) {
                    +Fmt.dayMonth(run.startedAt)
                }
            }

            trend.series.forEach { series ->
                svgElement(
                    "polyline",
                    mapOf(
                        "points" to series.counts.mapIndexed { index, value -> "${x(index)},${y(value)}" }
                            .joinToString(" "),
                        "fill" to "none",
                        "stroke" to series.color,
                        "stroke-width" to "2.5",
                        "stroke-linejoin" to "round",
                        "stroke-linecap" to "round",
                    ),
                    selfClosing = true,
                )
                series.counts.forEachIndexed { index, value ->
                    svgElement(
                        "circle",
                        mapOf(
                            "cx" to x(index).toString(),
                            "cy" to y(value).toString(),
                            "r" to "3",
                            "fill" to series.color,
                            "stroke" to "#fcffff",
                            "stroke-width" to "1",
                        ),
                        selfClosing = true,
                    )
                }
            }
        }

        figcaption(classes = "chart-figure__caption") { +caption }
    }
}

private fun niceCeiling(value: Int): Int {
    if (value <= 4) return 4
    val magnitude = generateSequence(1) { it * 10 }.first { it * 10 > value }
    return ((value + magnitude - 1) / magnitude) * magnitude
}
