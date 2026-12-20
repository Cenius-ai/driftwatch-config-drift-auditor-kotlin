package dev.driftwatch.routes

import dev.driftwatch.AppServices
import dev.driftwatch.web.Fmt
import dev.driftwatch.web.appShell
import dev.driftwatch.web.badge
import dev.driftwatch.web.chartFigure
import dev.driftwatch.web.trendChart
import dev.driftwatch.web.definitionRow
import dev.driftwatch.web.detailHeader
import dev.driftwatch.web.emptyState
import dev.driftwatch.web.groupList
import dev.driftwatch.web.kindTag
import dev.driftwatch.web.paneHead
import dev.driftwatch.web.sectionHeader
import kotlinx.html.span
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.p
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr

fun Route.groupRoutes(services: AppServices) {
    get("/groups") {
        val ctx = call.shellContext(services, "groups")
        val groups = services.hosts.groups()
        val trend = services.trends.load(6)

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Host groups",
                listPaneLabel = "Host groups",
                listPane = {
                    paneHead("Host groups", "${groups.size} declared")
                    groupList(groups, selectedId = null, now = ctx.now)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"fleet · grouping" }
                        h1(classes = "page-head__title") { +"Host groups" }
                        p(classes = "page-head__subtitle") {
                            +"Each group declares the package and setting baseline its hosts are measured against."
                        }
                    }
                }

                sectionHeader("Groups", "open findings come from the latest completed run")
                if (groups.isEmpty()) {
                    emptyState(
                        title = "No host groups declared",
                        body = "Seed or create a group with a baseline before enrolling hosts.",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Group" }
                                th { +"Environment" }
                                th(classes = "num") { +"Hosts" }
                                th(classes = "num") { +"Open drift" }
                                th { +"Recent drift per run" }
                                th { +"" }
                            }
                        }
                        tbody {
                            groups.forEach { group ->
                                val series = trend.series.firstOrNull { it.groupId == group.id }
                                tr {
                                    td {
                                        a(classes = "link", href = "/groups/${group.id}") { +group.name }
                                        span(classes = "cell-sub") { +group.description }
                                    }
                                    td { badge(group.environment, "env") }
                                    td(classes = "num") { +group.hostCount.toString() }
                                    td(classes = "num") { +group.openDrift.toString() }
                                    td(classes = "mono sparkline-text") {
                                        +(
                                            series?.counts?.joinToString(" · ") { it.toString() }
                                                ?: "no runs"
                                            )
                                    }
                                    td(classes = "row-action") {
                                        a(classes = "btn btn--secondary btn--sm", href = "/groups/${group.id}") {
                                            +"Open"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                p(classes = "note") {
                    +"Drift trend is shown oldest to newest, one number per completed audit run."
                }
            }
        }
    }

    get("/groups/{id}") {
        val ctx = call.shellContext(services, "groups")
        val id = call.pathId() ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Group not found", "That host group does not exist.",
        )
        val group = services.hosts.groupById(id) ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Group not found", "That host group does not exist.",
        )
        val groups = services.hosts.groups()
        val hosts = services.hosts.list(groupId = group.id)
        val baselines = services.baselines.all(group.id)
        val trend = services.trends.groupSeries(group, runLimit = 12)

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = group.name,
                listPaneLabel = "Host groups",
                listPane = {
                    paneHead("Host groups", "${groups.size} declared")
                    groupList(groups, selectedId = group.id, now = ctx.now)
                },
            ) {
                detailHeader(
                    title = group.name,
                    subtitle = "${group.environment} · ${Fmt.count(group.hostCount, "host")} · ${baselines.size} baseline keys",
                ) {
                    badge(group.environment, "env")
                    a(classes = "btn btn--secondary btn--sm", href = "/baselines/${group.id}") { +"Manage baseline" }
                }

                div(classes = "split") {
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"What this group is" }
                        p(classes = "note") { +group.description }
                        definitionRow("Environment", group.environment)
                        definitionRow("Hosts enrolled", group.hostCount.toString())
                        definitionRow("Baseline keys", baselines.size.toString())
                        definitionRow("Open findings", group.openDrift.toString())
                    }
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Drift trend" }
                        if (trend.runs.size < 2) {
                            p(classes = "note") { +"Run the audit at least twice to see a trend for this group." }
                        } else {
                            trendChart(
                                trend = trend,
                                caption = "Open drift items for ${group.name} on each completed run (UTC dates).",
                                accessibleLabel = "Line chart of open drift items recorded for ${group.name} across the last ${trend.runs.size} audit runs.",
                            )
                            p(classes = "note mono") {
                                +trend.series.firstOrNull()?.counts?.joinToString(" · ") { it.toString() }.orEmpty()
                            }
                        }
                    }
                }

                sectionHeader("Hosts in this group", "${hosts.size} enrolled")
                if (hosts.isEmpty()) {
                    emptyState(
                        title = "No hosts in this group",
                        body = "Enrol a host into ${group.name} to have it audited against this baseline.",
                        actionHref = "/hosts/new",
                        actionLabel = "Enrol host",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Host" }
                                th { +"OS" }
                                th { +"Agent" }
                                th { +"Status" }
                                th { +"Last seen" }
                                th(classes = "num") { +"Drift" }
                                th { +"" }
                            }
                        }
                        tbody {
                            hosts.forEach { host ->
                                tr {
                                    td { a(classes = "link mono", href = "/hosts/${host.id}") { +host.hostname } }
                                    td { +host.os }
                                    td(classes = "mono") { +host.agentVersion }
                                    td {
                                        badge(host.status, if (host.status == "online") "status-online" else "status-stale")
                                    }
                                    td { +Fmt.relative(host.lastSeenAt, ctx.now) }
                                    td(classes = "num") { +host.driftCount.toString() }
                                    td(classes = "row-action") {
                                        a(classes = "btn btn--ghost btn--sm", href = "/hosts/${host.id}") { +"Open" }
                                    }
                                }
                            }
                        }
                    }
                }

                sectionHeader("Declared baseline", "${baselines.size} keys")
                if (baselines.isEmpty()) {
                    emptyState(
                        title = "No baseline declared",
                        body = "Add the package and setting keys this group must match.",
                        actionHref = "/baselines/${group.id}",
                        actionLabel = "Add baseline keys",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Kind" }
                                th { +"Key" }
                                th { +"Expected value" }
                                th { +"Updated" }
                            }
                        }
                        tbody {
                            baselines.forEach { baseline ->
                                tr {
                                    td { kindTag(baseline.kind) }
                                    td(classes = "mono") { +baseline.key }
                                    td(classes = "mono") { +baseline.expectedValue }
                                    td {
                                        +Fmt.short(baseline.updatedAt)
                                        span(classes = "cell-sub") { +baseline.updatedBy }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
