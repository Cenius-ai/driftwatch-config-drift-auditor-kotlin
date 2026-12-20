package dev.driftwatch.web

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** All timestamps are stored and rendered in UTC; the label says so explicitly. */
object Fmt {
    private val stamp = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'", Locale.UK)
        .withZone(ZoneOffset.UTC)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.UK).withZone(ZoneOffset.UTC)
    private val shortDay = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.UK).withZone(ZoneOffset.UTC)

    fun timestamp(instant: Instant): String = stamp.format(instant)

    fun dayMonth(instant: Instant): String = dayMonth.format(instant)

    fun short(instant: Instant): String = shortDay.format(instant)

    fun relative(instant: Instant, now: Instant): String {
        val seconds = Duration.between(instant, now).seconds
        if (seconds < 0) return "just now"
        if (seconds < 60) return "${seconds}s ago"
        val minutes = seconds / 60
        if (minutes < 60) return "${minutes} min ago"
        val hours = minutes / 60
        if (hours < 24) return "${hours} h ago"
        val days = hours / 24
        if (days < 14) return "$days d ago"
        val weeks = days / 7
        if (weeks < 9) return "$weeks wk ago"
        return "${days / 30} mo ago"
    }

    fun count(value: Int, singular: String, plural: String = singular + "s"): String =
        if (value == 1) "1 $singular" else "$value $plural"

    fun hostname(value: String): String = value

    fun severityWord(raw: String): String = raw.lowercase().replaceFirstChar { it.titlecase(Locale.UK) }
}

fun escapeXml(value: String): String = buildString(value.length + 8) {
    value.forEach { char ->
        when (char) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(char)
        }
    }
}
