package dev.driftwatch.web

import dev.driftwatch.model.Severity

/**
 * Server-rendered SVG for the one chart that is not drawn inline: the severity breakdown.
 *
 * The drift trend is rendered as inline SVG by [trendChart] so it participates in the page's own
 * styling; this one is served as an image resource (`/charts/severity.svg`) because it needs no
 * interaction and keeps the dashboard markup compact. Colours are fixed hex values from the
 * committed palette — never `oklch()`, which canvas/vector consumers of the eras past did not parse.
 */
object Charts {

    private const val AXIS_TEXT = "#5a656e"
    private const val BG = "#fcffff"

    private val severityColors = mapOf(
        Severity.CRITICAL to "#c9302d",
        Severity.HIGH to "#d55e00",
        Severity.MEDIUM to "#0074ca",
        Severity.LOW to "#009e73",
    )

    fun severitySvg(counts: List<Pair<Severity, Int>>, width: Int = 520): String {
        val rows = Severity.entries.map { severity ->
            severity to (counts.firstOrNull { it.first == severity }?.second ?: 0)
        }
        val rowHeight = 30
        val height = rows.size * rowHeight + 12
        val labelWidth = 92
        val valueWidth = 40
        val barMax = width - labelWidth - valueWidth - 12
        val max = (rows.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)

        val svg = StringBuilder()
        svg.append(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $width $height" width="$width" height="$height" role="img" preserveAspectRatio="xMidYMid meet">""",
        )
        svg.append("""<rect width="$width" height="$height" fill="$BG"/>""")
        rows.forEachIndexed { index, (severity, count) ->
            val top = index * rowHeight + 6
            val barWidth = (count.toDouble() / max) * barMax
            svg.append(
                """<text x="0" y="${top + 15}" font-family="ui-monospace, monospace" font-size="11" fill="$AXIS_TEXT">${severity.name}</text>""",
            )
            svg.append("""<rect x="$labelWidth" y="${top + 4}" width="$barMax" height="14" fill="#e7eef3"/>""")
            if (count > 0) {
                svg.append(
                    """<rect x="$labelWidth" y="${top + 4}" width="${String.format("%.1f", barWidth)}" height="14" fill="${severityColors.getValue(severity)}"/>""",
                )
            }
            svg.append(
                """<text x="${width - 4}" y="${top + 15}" text-anchor="end" font-family="ui-monospace, monospace" font-size="12" fill="#0b141b">$count</text>""",
            )
        }
        svg.append("</svg>")
        return svg.toString()
    }
}
