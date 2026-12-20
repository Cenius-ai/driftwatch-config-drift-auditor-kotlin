package dev.driftwatch.routes

import dev.driftwatch.web.respondErrorPage
import dev.driftwatch.auth.encode
import kotlinx.html.id
import dev.driftwatch.web.hiddenField
import dev.driftwatch.auth.requireUser
import dev.driftwatch.auth.form
import dev.driftwatch.AppServices
import dev.driftwatch.model.DriftFilter
import dev.driftwatch.model.DriftRow
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.service.OperatorActions
import dev.driftwatch.web.Fmt
import dev.driftwatch.web.appShell
import dev.driftwatch.web.definitionRow
import dev.driftwatch.web.detailHeader
import dev.driftwatch.web.driftCompactList
import dev.driftwatch.web.emptyState
import dev.driftwatch.web.fieldLabel
import dev.driftwatch.web.flashBanner
import dev.driftwatch.web.kindTag
import dev.driftwatch.web.paneHead
import dev.driftwatch.web.sectionHeader
import dev.driftwatch.web.severityBadge
import dev.driftwatch.web.statusBadge
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.input
import kotlinx.html.li
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.textArea
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.html.InputType

fun Route.driftRoutes(services: AppServices) {
    val actions = services.operatorActions

    get("/drift") {
        val ctx = call.shellContext(services, "drift")
        val filter = DriftFilter(
            status = call.queryStatus(),
            severity = call.querySeverity(),
            groupId = call.queryId("group"),
            search = call.queryText("q"),
        )
        val latest = services.audits.latestCompleted()
        val items = services.drift.list(filter, runId = latest?.id, limit = 100)
        val groups = services.hosts.groups()
        val severityCounts = latest?.let { services.drift.openBySeverity(it.id) }.orEmpty()
        val statusCounts = latest?.let { services.drift.countsForRun(it.id) }.orEmpty()
        val filterQuery = buildFilterQuery(filter)

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Drift report",
                listPaneLabel = "Report filters",
                listPane = {
                    paneHead("Report filters", "latest run${latest?.let { " #${it.id}" } ?: ""}")
                    form(method = FormMethod.get, action = "/drift", classes = "filter-form") {
                        div(classes = "field") {
                            fieldLabel("status", "Status")
                            select(classes = "input") {
                                id = "status"
                                name = "status"
                                option {
                                    value = ""
                                    if (filter.status == null) attributes["selected"] = "selected"
                                    +"Any status"
                                }
                                DriftStatus.entries.forEach { status ->
                                    option {
                                        value = status.name
                                        if (filter.status == status) attributes["selected"] = "selected"
                                        +status.name.lowercase().replaceFirstChar { it.uppercase() }
                                    }
                                }
                            }
                        }
                        div(classes = "field") {
                            fieldLabel("severity", "Severity")
                            select(classes = "input") {
                                id = "severity"
                                name = "severity"
                                option {
                                    value = ""
                                    if (filter.severity == null) attributes["selected"] = "selected"
                                    +"Any severity"
                                }
                                Severity.entries.forEach { severity ->
                                    option {
                                        value = severity.name
                                        if (filter.severity == severity) attributes["selected"] = "selected"
                                        +Fmt.severityWord(severity.name)
                                    }
                                }
                            }
                        }
                        div(classes = "field") {
                            fieldLabel("group", "Host group")
                            select(classes = "input") {
                                id = "group"
                                name = "group"
                                option {
                                    value = ""
                                    if (filter.groupId == null) attributes["selected"] = "selected"
                                    +"All groups"
                                }
                                groups.forEach { group ->
                                    option {
                                        value = group.id.toString()
                                        if (filter.groupId == group.id) attributes["selected"] = "selected"
                                        +group.name
                                    }
                                }
                            }
                        }
                        div(classes = "field") {
                            fieldLabel("q", "Search host or key")
                            input(type = InputType.search, classes = "input") {
                                id = "q"
                                name = "q"
                                value = filter.search.orEmpty()
                                placeholder = "edge-fra or ssh."
                                attributes["maxlength"] = "64"
                            }
                        }
                        div(classes = "filter-form__actions") {
                            button(type = ButtonType.submit, classes = "btn btn--primary btn--sm") { +"Apply filters" }
                            a(classes = "btn btn--ghost btn--sm", href = "/drift") { +"Clear" }
                        }
                    }
                    sectionHeader("Breakdown", "open findings in this run")
                    ul(classes = "breakdown") {
                        Severity.entries.forEach { severity ->
                            val count = severityCounts.firstOrNull { it.first == severity }?.second ?: 0
                            li(classes = "breakdown__row") {
                                severityBadge(severity)
                                span(classes = "breakdown__value") { +count.toString() }
                            }
                        }
                    }
                    ul(classes = "breakdown") {
                        DriftStatus.entries.forEach { status ->
                            val count = statusCounts[status] ?: 0
                            li(classes = "breakdown__row") {
                                statusBadge(status)
                                span(classes = "breakdown__value") { +count.toString() }
                            }
                        }
                    }
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"compliance · drift report" }
                        h1(classes = "page-head__title") { +"Drift report" }
                        p(classes = "page-head__subtitle") {
                            +"${items.size} findings"
                            val described = filter.describe()
                            if (described.isNotEmpty()) +" · filtered by $described"
                            if (latest != null) +" · run #${latest.id}, ${Fmt.timestamp(latest.startedAt)}"
                        }
                    }
                }
                call.flash()?.let { flashBanner(it.message, it.tone) }

                if (items.isEmpty()) {
                    emptyState(
                        title = if (filter.describe().isEmpty()) "No findings in the latest run" else "No findings match these filters",
                        body = if (filter.describe().isEmpty()) {
                            "Every host matched its declared baseline. Run a fresh audit to check again."
                        } else {
                            "Try widening the status, severity or host group filter."
                        },
                        actionHref = if (filter.describe().isEmpty()) "/audits" else "/drift",
                        actionLabel = if (filter.describe().isEmpty()) "Open audit runs" else "Clear filters",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Host" }
                                th { +"Group" }
                                th { +"Kind" }
                                th { +"Key" }
                                th { +"Baseline" }
                                th { +"Recorded" }
                                th { +"Severity" }
                                th { +"Status" }
                                th { +"" }
                            }
                        }
                        tbody {
                            items.forEach { item ->
                                tr {
                                    td {
                                        a(classes = "link", href = "/hosts/${item.hostId}") { +item.hostname }
                                    }
                                    td { +item.groupName }
                                    td { kindTag(item.kind) }
                                    td(classes = "mono") { +item.key }
                                    td(classes = "mono") { +item.expectedValue }
                                    td(classes = "mono") {
                                        +if (item.actualValue == null) "missing" else item.actualValue
                                    }
                                    td { severityBadge(item.severity) }
                                    td { statusBadge(item.status) }
                                    td(classes = "row-action") {
                                        a(
                                            classes = "btn btn--secondary btn--sm",
                                            href = "/drift/${item.id}$filterQuery",
                                        ) { +"Review" }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    get("/drift/{id}") {
        val ctx = call.shellContext(services, "drift")
        val driftId = call.pathId() ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Finding not found", "That drift item does not exist.",
        )
        val item = services.drift.byId(driftId) ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Finding not found", "That drift item does not exist or was removed.",
        )
        val siblings = services.drift.list(runId = item.runId, limit = 100)
        val baseline = services.baselines.findFor(item.groupId, item.kind, item.key)

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Finding #${item.id}",
                listPaneLabel = "Drift items in run #${item.runId}",
                listPane = {
                    paneHead("Run #${item.runId}", "${siblings.size} findings recorded")
                    driftCompactList(siblings, selectedId = item.id, now = ctx.now)
                },
            ) {
                call.flash()?.let { flashBanner(it.message, it.tone) }
                detailHeader(
                    title = "${item.hostname} · ${item.key}",
                    subtitle = "${item.groupName} · recorded ${Fmt.timestamp(item.createdAt)}",
                ) {
                    statusBadge(item.status)
                }

                div(classes = "split") {
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Comparison" }
                        definitionRow("Value kind", item.kind.name.lowercase())
                        definitionRow("Declared baseline", item.expectedValue, mono = true)
                        definitionRow("Recorded on host", item.actualValue ?: "missing — the key was not reported", mono = true)
                        definitionRow("Severity", Fmt.severityWord(item.severity.name))
                        definitionRow("Audit run", "#${item.runId} · ${Fmt.timestamp(item.runStartedAt)}")
                        if (item.resolvedAt != null) {
                            definitionRow(
                                "Resolved",
                                "${Fmt.timestamp(item.resolvedAt)} by ${item.resolvedBy ?: "operator"}",
                            )
                        }
                    }
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Operator decision" }
                        if (item.status == DriftStatus.OPEN) {
                            p(classes = "note") {
                                +"Acknowledging keeps the baseline and records who accepted the risk. Accepting rewrites the ${item.groupName} baseline to the recorded value — past runs keep their own history."
                            }
                            form(
                                method = FormMethod.post,
                                action = "/drift/${item.id}/acknowledge",
                                classes = "form form--inline",
                            ) {
                                attributes["data-guard"] = "true"
                                hiddenField("_csrf", ctx.csrfToken)
                                div(classes = "field field--grow") {
                                    fieldLabel("note", "Note (optional)", "stored with the acknowledgement")
                                    textArea(classes = "input input--area") {
                                        id = "note"
                                        name = "note"
                                        attributes["rows"] = "2"
                                        attributes["maxlength"] = "400"
                                    }
                                }
                                button(type = ButtonType.submit, classes = "btn btn--secondary") { +"Acknowledge" }
                            }
                            if (baseline != null && item.actualValue != null) {
                                p(classes = "note") {
                                    +"Current ${item.groupName} baseline: "
                                    span(classes = "mono") { +baseline.expectedValue }
                                    +" — accepting replaces it with "
                                    span(classes = "mono") { +item.actualValue }
                                    +"."
                                }
                            }
                            form(
                                method = FormMethod.post,
                                action = "/drift/${item.id}/accept-baseline",
                                classes = "form",
                            ) {
                                attributes["data-guard"] = "true"
                                attributes["data-confirm"] = "Accept the recorded value as the new baseline for ${item.groupName}?"
                                hiddenField("_csrf", ctx.csrfToken)
                                button(type = ButtonType.submit, classes = "btn btn--primary") {
                                    if (item.actualValue == null) {
                                        attributes["disabled"] = "disabled"
                                        +"Accept as baseline (needs a recorded value)"
                                    } else {
                                        +"Accept as the new baseline"
                                    }
                                }
                            }
                            if (item.actualValue == null) {
                                p(classes = "field__error") {
                                    +"A missing value cannot become a baseline. Enrol the host or acknowledge the finding instead."
                                }
                            }
                        } else {
                            p(classes = "note") {
                                +"This finding was resolved as ${item.status.name.lowercase()} by ${item.resolvedBy ?: "an operator"}"
                                if (item.resolvedAt != null) +" on ${Fmt.timestamp(item.resolvedAt)}"
                                +"."
                            }
                            if (item.note != null) {
                                definitionRow("Note", item.note)
                            }
                            p(classes = "note") {
                                +"Baseline mutations are auditable in the baselines view; historical runs are never rewritten."
                            }
                            a(classes = "btn btn--secondary btn--sm", href = "/drift") { +"Back to the report" }
                        }
                    }
                }

                if (item.note != null && item.status == DriftStatus.OPEN) {
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Previous note" }
                        p(classes = "note") { +item.note }
                    }
                }
            }
        }
    }

    post("/drift/{id}/acknowledge") {
        val ctx = call.shellContext(services, "drift")
        val driftId = call.pathId() ?: return@post call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Finding not found", "That drift item does not exist.",
        )
        val user = call.requireUser()
        val note = call.formRaw("note", 400).trim().ifEmpty { null }
        val flash = when (actions.acknowledge(driftId, user.username, note)) {
            OperatorActions.AckResult.Acknowledged -> "ACKNOWLEDGED"
            OperatorActions.AckResult.AlreadyResolved -> "ALREADY_RESOLVED"
            OperatorActions.AckResult.NotFound -> return@post call.respondMissing(
                ctx, HttpStatusCode.NotFound, "Finding not found", "That drift item does not exist or was removed.",
            )
        }
        call.respondRedirect("/drift/$driftId?flash=$flash")
    }

    post("/drift/{id}/accept-baseline") {
        val ctx = call.shellContext(services, "drift")
        val driftId = call.pathId() ?: return@post call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Finding not found", "That drift item does not exist.",
        )
        val user = call.requireUser()
        val flash = when (actions.acceptAsBaseline(driftId, user.username)) {
            OperatorActions.AcceptResult.Accepted -> "BASELINE_ACCEPTED"
            OperatorActions.AcceptResult.AlreadyResolved -> "ALREADY_RESOLVED"
            OperatorActions.AcceptResult.MissingValue -> "BASELINE_REJECTED_MISSING"
            OperatorActions.AcceptResult.NotFound -> return@post call.respondMissing(
                ctx, HttpStatusCode.NotFound, "Finding not found", "That drift item does not exist or was removed.",
            )
        }
        call.respondRedirect("/drift/$driftId?flash=$flash")
    }
}

internal fun buildFilterQuery(filter: DriftFilter): String {
    val parts = mutableListOf<String>()
    filter.status?.let { parts += "status=${it.name}" }
    filter.severity?.let { parts += "severity=${it.name}" }
    filter.groupId?.let { parts += "group=$it" }
    filter.search?.takeIf { it.isNotBlank() }?.let { parts += "q=${encode(it)}" }
    return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
}

internal suspend fun io.ktor.server.application.ApplicationCall.respondMissing(
    ctx: dev.driftwatch.web.ShellContext,
    status: HttpStatusCode,
    heading: String,
    message: String,
) {
    respondErrorPage(ctx.user, ctx.csrfToken, status, heading, message)
}
