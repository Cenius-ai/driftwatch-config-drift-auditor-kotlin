package dev.driftwatch.routes

import dev.driftwatch.auth.requireUser
import dev.driftwatch.web.hiddenField
import kotlinx.html.span
import dev.driftwatch.AppServices
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.web.Fmt
import dev.driftwatch.web.appShell
import dev.driftwatch.web.badge
import dev.driftwatch.web.definitionRow
import dev.driftwatch.web.detailHeader
import dev.driftwatch.web.emptyState
import dev.driftwatch.web.flashBanner
import dev.driftwatch.web.kindTag
import dev.driftwatch.web.paneHead
import dev.driftwatch.web.runList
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
import kotlinx.html.p
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr

fun Route.auditRoutes(services: AppServices) {
    get("/audits") {
        val ctx = call.shellContext(services, "audits")
        val runs = services.audits.list(30)
        val latest = services.audits.latestCompleted()

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Audit runs",
                listPaneLabel = "Audit runs",
                listPane = {
                    paneHead("Audit runs", "${runs.size} recorded")
                    runList(runs, selectedId = latest?.id)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"evaluation · runs" }
                        h1(classes = "page-head__title") { +"Audit runs" }
                        p(classes = "page-head__subtitle") {
                            +"Every run snapshots the recorded values of each host and compares them with the baseline that applies to its group."
                        }
                    }
                    div(classes = "page-head__actions") {
                        form(method = FormMethod.post, action = "/audits", classes = "inline-form") {
                            attributes["data-guard"] = "true"
                            hiddenField("_csrf", ctx.csrfToken)
                            button(type = ButtonType.submit, classes = "btn btn--primary") { +"Run audit now" }
                        }
                    }
                }
                call.flash()?.let { flashBanner(it.message, it.tone) }

                sectionHeader("All runs", "newest first")
                if (runs.isEmpty()) {
                    emptyState(
                        title = "No audit has run yet",
                        body = "Run the first audit to create a baseline comparison for every enrolled host.",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Run" }
                                th { +"Started (UTC)" }
                                th { +"Completed" }
                                th { +"Triggered by" }
                                th(classes = "num") { +"Hosts" }
                                th(classes = "num") { +"Drift" }
                                th { +"Note" }
                                th { +"" }
                            }
                        }
                        tbody {
                            runs.forEach { run ->
                                tr {
                                    td { a(classes = "link", href = "/audits/${run.id}") { +"#${run.id}" } }
                                    td { +Fmt.timestamp(run.startedAt) }
                                    td { +(run.completedAt?.let { Fmt.short(it) } ?: "running") }
                                    td(classes = "mono") { +run.triggeredBy }
                                    td(classes = "num") { +run.hostsChecked.toString() }
                                    td(classes = "num") { +run.driftCount.toString() }
                                    td(classes = "muted-cell") { +(run.note ?: "—") }
                                    td(classes = "row-action") {
                                        a(classes = "btn btn--ghost btn--sm", href = "/audits/${run.id}") { +"Open" }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    post("/audits") {
        val user = call.requireUser()
        val result = services.auditService.runAudit(user.username)
        call.respondRedirect("/audits/${result.runId}?flash=AUDIT_COMPLETE")
    }

    get("/audits/{id}") {
        val ctx = call.shellContext(services, "audits")
        val id = call.pathId() ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Run not found", "That audit run does not exist.",
        )
        val run = services.audits.byId(id) ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Run not found", "That audit run does not exist.",
        )
        val runs = services.audits.list(30)
        val items = services.drift.forRun(run.id)
        val statusCounts = services.drift.countsForRun(run.id)
        val severityCounts = statusCounts.entries.sumOf { it.value }

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Run #${run.id}",
                listPaneLabel = "Audit runs",
                listPane = {
                    paneHead("Audit runs", "${runs.size} recorded")
                    runList(runs, selectedId = run.id)
                },
            ) {
                call.flash()?.let { flashBanner(it.message, it.tone) }
                detailHeader(
                    title = "Run #${run.id}",
                    subtitle = "${Fmt.timestamp(run.startedAt)} · triggered by ${run.triggeredBy}",
                ) {
                    badge(run.status.name.lowercase(), if (run.status.name == "COMPLETED") "status-online" else "status-stale")
                }

                div(classes = "split") {
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Run facts" }
                        definitionRow("Started", Fmt.timestamp(run.startedAt))
                        definitionRow("Completed", run.completedAt?.let { Fmt.timestamp(it) } ?: "in progress")
                        definitionRow("Triggered by", run.triggeredBy)
                        definitionRow("Hosts evaluated", run.hostsChecked.toString())
                        definitionRow("Findings recorded", "$severityCounts total")
                        if (run.note != null) definitionRow("Note", run.note)
                    }
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Status breakdown" }
                        DriftStatus.entries.forEach { status ->
                            definitionRow(
                                status.name.lowercase().replaceFirstChar { it.uppercase() },
                                (statusCounts[status] ?: 0).toString(),
                            )
                        }
                        val critical = items.count { it.severity == Severity.CRITICAL }
                        definitionRow("Critical findings", critical.toString())
                        a(classes = "btn btn--secondary btn--sm", href = "/drift") { +"Open the drift report" }
                    }
                }

                sectionHeader("Findings in this run", "${items.size} recorded")
                if (items.isEmpty()) {
                    emptyState(
                        title = "Clean run",
                        body = "Every host matched its declared baseline when this audit ran.",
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
                                    td { a(classes = "link mono", href = "/hosts/${item.hostId}") { +item.hostname } }
                                    td { +item.groupName }
                                    td { kindTag(item.kind) }
                                    td(classes = "mono") { +item.key }
                                    td(classes = "mono") { +item.expectedValue }
                                    td(classes = "mono") { +if (item.actualValue == null) "missing" else item.actualValue }
                                    td { severityBadge(item.severity) }
                                    td { statusBadge(item.status) }
                                    td(classes = "row-action") {
                                        a(classes = "btn btn--ghost btn--sm", href = "/drift/${item.id}") { +"Open" }
                                    }
                                }
                            }
                        }
                    }
                }
                p(classes = "note") {
                    +"A run is an immutable snapshot: acknowledging or accepting a finding never changes the findings recorded by this or any earlier run."
                }
            }
        }
    }
}
