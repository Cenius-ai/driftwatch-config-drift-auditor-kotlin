package dev.driftwatch.web

import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.model.ValueKind
import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.HtmlTagMarker
import kotlinx.html.id
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.ul
import kotlinx.html.InputType

@HtmlTagMarker
fun FlowContent.badge(text: String, modifier: String) {
    span(classes = "badge badge--$modifier") { +text }
}

fun FlowContent.severityBadge(severity: Severity) {
    badge(Fmt.severityWord(severity.name), "severity-${severity.name.lowercase()}")
}

fun FlowContent.statusBadge(status: DriftStatus) {
    val modifier = when (status) {
        DriftStatus.OPEN -> "open"
        DriftStatus.ACKNOWLEDGED -> "acknowledged"
        DriftStatus.ACCEPTED -> "accepted"
    }
    badge(status.name.lowercase().replaceFirstChar { it.uppercase() }, modifier)
}

fun FlowContent.kindTag(kind: ValueKind) {
    badge(kind.name.lowercase(), if (kind == ValueKind.PACKAGE) "kind-package" else "kind-setting")
}

/** The product's signature annotation: a 10px uppercase chip hanging off a 1px leader line. */
@HtmlTagMarker
fun FlowContent.metricFlag(label: String, tone: String = "neutral") {
    div(classes = "metric-flag metric-flag--$tone") {
        span(classes = "metric-flag__line")
        span(classes = "metric-flag__label") { +label }
    }
}

@HtmlTagMarker
fun FlowContent.statCard(
    label: String,
    value: String,
    meta: String,
    flag: String? = null,
    tone: String = "plain",
) {
    div(classes = "stat stat--$tone") {
        span(classes = "stat__label") { +label }
        span(classes = "stat__value") { +value }
        span(classes = "stat__meta") { +meta }
        if (flag != null) metricFlag(flag)
    }
}

@HtmlTagMarker
fun FlowContent.sectionHeader(title: String, meta: String? = null, trailing: (DIV.() -> Unit)? = null) {
    div(classes = "section-head") {
        h2(classes = "section-head__title") { +title }
        if (meta != null) span(classes = "section-head__meta") { +meta }
        if (trailing != null) div(classes = "section-head__actions") { trailing() }
    }
}

@HtmlTagMarker
fun FlowContent.emptyState(
    title: String,
    body: String,
    actionHref: String? = null,
    actionLabel: String? = null,
) {
    div(classes = "empty") {
        p(classes = "empty__title") { +title }
        p(classes = "empty__body") { +body }
        if (actionHref != null && actionLabel != null) {
            a(classes = "btn btn--secondary btn--sm", href = actionHref) { +actionLabel }
        }
    }
}

@HtmlTagMarker
fun FlowContent.note(text: String) {
    p(classes = "note") { +text }
}

@HtmlTagMarker
fun FlowContent.fieldLabel(forId: String, text: String, hint: String? = null) {
    label(classes = "field__label") {
        htmlFor = forId
        +text
        if (hint != null) span(classes = "field__hint") { +hint }
    }
}

@HtmlTagMarker
fun FlowContent.fieldError(id: String, message: String?) {
    if (message == null) return
    p(classes = "field__error") {
        this.id = "$id-error"
        +message
    }
}

@HtmlTagMarker
fun FlowContent.textInput(
    id: String,
    name: String,
    value: String = "",
    type: InputType = InputType.text,
    placeholder: String? = null,
    required: Boolean = false,
    invalid: Boolean = false,
    autocomplete: String? = null,
    inputMode: String? = null,
    maxLength: Int? = null,
) {
    input(type = type, classes = "input") {
        this.id = id
        this.name = name
        this.value = value
        if (placeholder != null) this.placeholder = placeholder
        if (required) attributes["required"] = "required"
        if (autocomplete != null) attributes["autocomplete"] = autocomplete
        if (inputMode != null) attributes["inputmode"] = inputMode
        if (maxLength != null) attributes["maxlength"] = maxLength.toString()
        if (invalid) {
            attributes["aria-invalid"] = "true"
            attributes["aria-describedby"] = "$id-error"
        }
    }
}

@HtmlTagMarker
fun FlowContent.hiddenField(name: String, value: String) {
    input(type = InputType.hidden, name = name) {
        this.value = value
    }
}

@HtmlTagMarker
fun FlowContent.definitionRow(label: String, value: String, mono: Boolean = false) {
    div(classes = "kv") {
        span(classes = "kv__key") { +label }
        span(if (mono) "kv__value kv__value--mono" else "kv__value") { +value }
    }
}

@HtmlTagMarker
fun FlowContent.bulletList(items: List<String>) {
    ul(classes = "bullets") {
        items.forEach { item -> li { +item } }
    }
}

@HtmlTagMarker
fun FlowContent.detailHeader(title: String, subtitle: String, trailing: (DIV.() -> Unit)? = null) {
    div(classes = "detail-head") {
        div(classes = "detail-head__text") {
            h1(classes = "detail-head__title") { +title }
            p(classes = "detail-head__subtitle") { +subtitle }
        }
        if (trailing != null) div(classes = "detail-head__actions") { trailing() }
    }
}

@HtmlTagMarker
fun FlowContent.panel(title: String?, content: (DIV.() -> Unit)) {
    div(classes = "panel") {
        if (title != null) h3(classes = "panel__title") { +title }
        content()
    }
}

@HtmlTagMarker
fun DIV.toolbar(content: DIV.() -> Unit) {
    div(classes = "toolbar") { content() }
}
