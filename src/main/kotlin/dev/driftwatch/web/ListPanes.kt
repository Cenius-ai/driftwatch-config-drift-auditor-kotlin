package dev.driftwatch.web

import dev.driftwatch.model.AuditRun
import dev.driftwatch.model.DriftRow
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.HostGroup
import dev.driftwatch.model.HostRow
import java.time.Instant
import kotlinx.html.DIV
import kotlinx.html.HtmlTagMarker
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.span

/** Header for the middle (context) pane: what this list is, and how much is in it. */
@HtmlTagMarker
fun DIV.paneHead(title: String, meta: String) {
    div(classes = "pane-head") {
        h2(classes = "pane-head__title") { +title }
        p(classes = "pane-head__meta") { +meta }
    }
}

@HtmlTagMarker
fun DIV.paneEmpty(text: String) {
    p(classes = "pane-empty") { +text }
}

@HtmlTagMarker
fun DIV.groupList(groups: List<HostGroup>, selectedId: Long?, now: Instant) {
    if (groups.isEmpty()) {
        paneEmpty("No host groups are declared yet.")
        return
    }
    nav(classes = "list") {
        attributes["aria-label"] = "Host groups"
        groups.forEach { group ->
            a(classes = "list-row" + if (group.id == selectedId) " is-selected" else "", href = "/groups/${group.id}") {
                if (group.id == selectedId) attributes["aria-current"] = "page"
                span(classes = "list-row__title") { +group.name }
                span(classes = "list-row__meta") {
                    +"${Fmt.count(group.hostCount, "host")} · ${group.environment}"
                }
                if (group.openDrift > 0) {
                    span(classes = "list-row__count") {
                        attributes["aria-label"] = "${group.openDrift} open drift items"
                        +group.openDrift.toString()
                    }
                } else {
                    span(classes = "list-row__ok") { +"clean" }
                }
            }
        }
    }
}

@HtmlTagMarker
fun DIV.hostList(hosts: List<HostRow>, selectedId: Long?, now: Instant) {
    if (hosts.isEmpty()) {
        paneEmpty("No hosts match this view.")
        return
    }
    nav(classes = "list") {
        attributes["aria-label"] = "Enrolled hosts"
        hosts.forEach { host ->
            a(classes = "list-row" + if (host.id == selectedId) " is-selected" else "", href = "/hosts/${host.id}") {
                if (host.id == selectedId) attributes["aria-current"] = "page"
                span(classes = "list-row__title") { +host.hostname }
                span(classes = "list-row__meta") { +"${host.groupName} · ${Fmt.relative(host.lastSeenAt, now)}" }
                if (host.driftCount > 0) {
                    span(classes = "list-row__count list-row__count--alert") {
                        attributes["aria-label"] = "${host.driftCount} drift items on this host"
                        +host.driftCount.toString()
                    }
                } else {
                    span(classes = "list-row__ok") { +"clean" }
                }
            }
        }
    }
}

@HtmlTagMarker
fun DIV.driftCompactList(items: List<DriftRow>, selectedId: Long?, now: Instant) {
    if (items.isEmpty()) {
        paneEmpty("Nothing in the drift report matches these filters.")
        return
    }
    nav(classes = "list") {
        attributes["aria-label"] = "Drift items"
        items.forEach { item ->
            a(classes = "list-row" + if (item.id == selectedId) " is-selected" else "", href = "/drift/${item.id}") {
                if (item.id == selectedId) attributes["aria-current"] = "page"
                span(classes = "list-row__title") { +item.hostname }
                span(classes = "list-row__meta") { +item.key }
                span(classes = "list-row__severity list-row__severity--${item.severity.name.lowercase()}") {
                    attributes["aria-label"] = "${item.severity.name.lowercase()} severity"
                    +item.severity.name.lowercase()
                }
                if (item.status != DriftStatus.OPEN) {
                    span(classes = "list-row__ok") { +item.status.name.lowercase() }
                }
            }
        }
    }
}

@HtmlTagMarker
fun DIV.runList(runs: List<AuditRun>, selectedId: Long?) {
    if (runs.isEmpty()) {
        paneEmpty("No audit has run yet.")
        return
    }
    nav(classes = "list") {
        attributes["aria-label"] = "Audit runs"
        runs.forEach { run ->
            a(classes = "list-row" + if (run.id == selectedId) " is-selected" else "", href = "/audits/${run.id}") {
                if (run.id == selectedId) attributes["aria-current"] = "page"
                span(classes = "list-row__title") { +"Run #${run.id}" }
                span(classes = "list-row__meta") {
                    +"${Fmt.short(run.startedAt)} UTC · ${Fmt.count(run.hostsChecked, "host")}"
                }
                span(classes = if (run.driftCount > 0) "list-row__count" else "list-row__ok") {
                    +if (run.driftCount > 0) run.driftCount.toString() else "clean"
                }
            }
        }
    }
}
