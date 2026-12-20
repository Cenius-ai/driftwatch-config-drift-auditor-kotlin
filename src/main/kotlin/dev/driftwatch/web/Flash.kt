package dev.driftwatch.web

import kotlinx.html.FlowContent
import kotlinx.html.HtmlTagMarker
import kotlinx.html.div
import kotlinx.html.p
import kotlinx.html.span

/**
 * Post/Redirect/Get feedback is carried by an enum key only — never by free-text in the query
 * string, which would turn the banner into a reflected XSS sink.
 */
enum class FlashKey(val message: String, val tone: String = "ok") {
    SIGNED_OUT("You have been signed out.", "ok"),
    ACKNOWLEDGED("Drift item acknowledged. The baseline was left untouched.", "ok"),
    ALREADY_RESOLVED("That drift item was already resolved.", "warn"),
    BASELINE_ACCEPTED("Recorded as the new baseline for the host group. Historical runs keep their own values.", "ok"),
    BASELINE_SAVED("Baseline entry saved for this host group.", "ok"),
    HOST_CREATED("Host enrolled. It now reports the group baseline and will be audited on the next run.", "ok"),
    AUDIT_COMPLETE("Audit finished. The new run is open below.", "ok"),
    NOT_FOUND("That record does not exist or was removed.", "error"),
    ;

    companion object {
        fun fromKey(raw: String?): FlashKey? =
            raw?.let { key -> entries.firstOrNull { it.name.equals(key.trim(), ignoreCase = true) } }
    }
}

@HtmlTagMarker
fun FlowContent.flashBanner(message: String, tone: String) {
    val role = if (tone == "error" || tone == "warn") "alert" else "status"
    div(classes = "flash flash--$tone") {
        attributes["role"] = role
        span(classes = "flash__mark") { +"!" }
        p(classes = "flash__text") { +message }
    }
}
