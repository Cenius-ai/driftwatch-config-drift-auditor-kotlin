package dev.driftwatch.routes

import kotlinx.html.li
import kotlinx.html.ul
import dev.driftwatch.AppServices
import dev.driftwatch.model.DriftFilter
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.web.appShell
import dev.driftwatch.web.chartFigure
import dev.driftwatch.web.trendChart
import dev.driftwatch.web.emptyState
import dev.driftwatch.web.flashBanner
import dev.driftwatch.web.groupList
import dev.driftwatch.web.metricFlag
import dev.driftwatch.web.paneHead
import dev.driftwatch.web.sectionHeader
import dev.driftwatch.web.severityBadge
import dev.driftwatch.web.statCard
import dev.driftwatch.web.statusBadge
import dev.driftwatch.web.Fmt
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.time.Instant
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr

fun Route.dashboardRoutes(services: AppServices) {
    // Reached only with a valid session: the auth gate renders the sign-in screen for anonymous
    // visitors at "/" instead of letting the request through.
    get("/") {
        val ctx = call.shellContext(services, "dashboard")
        val latest = services.audits.latestCompleted()
        val runId = latest?.id
        val groups = services.hosts.groups()
        val statusCounts = runId?.let { services.drift.countsForRun(it) }.orEmpty()
        val open = statusCounts[DriftStatus.OPEN] ?: 0
        val acknowledged = statusCounts[DriftStatus.ACKNOWLEDGED] ?: 0
        val accepted = statusCounts[DriftStatus.ACCEPTED] ?: 0
        val severityCounts = runId?.let { services.drift.openBySeverity(it) }.orEmpty()
        val criticalOpen = severityCounts.firstOrNull { it.first == Severity.CRITICAL }?.second ?: 0
        val compliant = runId?.let { services.drift.compliantHostCount(it) } ?: 0
        val totalHosts = services.hosts.count()
        val trend = services.trends.load(8)
        val recentRuns = services.audits.list(5)
        val attention = services.drift.list(DriftFilter(status = DriftStatus.OPEN), runId = runId, limit = 6)
        val totalFindings = statusCounts.values.sum()

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Dashboard",
                listPaneLabel = "Host groups",
                listPane = {
                    paneHead("Host groups", "${groups.size} groups · ${Fmt.count(totalHosts, "host")}")
                    groupList(groups, selectedId = null, now = ctx.now)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"workspace · all host groups" }
                        h1(classes = "page-head__title") { +"Drift overview" }
                        p(classes = "page-head__subtitle") {
                            if (latest?.completedAt != null) {
                                +"${Fmt.count(totalHosts, "host")} enrolled · last audit ${Fmt.timestamp(latest.startedAt)} (${Fmt.relative(latest.startedAt, ctx.now)})"
                            } else {
                                +"${Fmt.count(totalHosts, "host")} enrolled · no audit has completed yet"
                            }
                        }
                    }
                }
                call.flash()?.let { flashBanner(it.message, it.tone) }

                if (latest == null) {
                    emptyState(
                        title = "No audit has run yet",
                        body = "Run an audit to compare every enrolled host with its group baseline.",
                        actionHref = "/audits",
                        actionLabel = "Open audit runs",
                    )
                    return@appShell
                }

                div(classes = "bento") {
                    section(classes = "bento__cell bento__cell--anchor") {
                        sectionHeader(
                            title = "Open drift per host group",
                            meta = "last ${trend.runs.size} completed audits",
                        )
                        if (trend.runs.isEmpty()) {
                            p(classes = "note") { +"Not enough history yet — run the audit a second time to draw a trend." }
                        } else {
                            trendChart(
                                trend = trend,
                                caption = "Open drift items per host group on each completed audit run (UTC dates).",
                                accessibleLabel = "Line chart of open drift item counts per host group across the last ${trend.runs.size} audit runs.",
                            )
                            ul(classes = "legend") {
                                trend.series.forEachIndexed { index, series ->
                                    li(classes = "legend__item") {
                                        span(classes = "legend__swatch legend__swatch--${index + 1}") { }
                                        span(classes = "legend__name") { +series.groupName }
                                        span(classes = "legend__value") {
                                            +"${series.counts.lastOrNull() ?: 0} open in latest"
                                        }
                                    }
                                }
                            }
                        }
                    }

                    section(classes = "bento__cell bento__cell--stat") {
                        statCard(
                            label = "Open findings",
                            value = open.toString(),
                            meta = "of $totalFindings recorded in run #${latest.id}",
                            flag = if (open > 0) "needs triage" else "all clear",
                            tone = if (open > 0) "alert" else "plain",
                        )
                    }

                    section(classes = "bento__cell bento__cell--stat") {
                        statCard(
                            label = "Compliant hosts",
                            value = "$compliant/$totalHosts",
                            meta = "matched every baseline key",
                            flag = "latest run",
                        )
                    }

                    section(classes = "bento__cell bento__cell--accent") {
                        div(classes = "accent-cell") {
                            span(classes = "accent-cell__label") { +"Last audit" }
                            span(classes = "accent-cell__value") { +"#${latest.id}" }
                            span(classes = "accent-cell__meta") {
                                +"${Fmt.timestamp(latest.startedAt)} · ${latest.triggeredBy}"
                            }
                            a(classes = "accent-cell__link", href = "/audits/${latest.id}") { +"Open run →" }
                        }
                    }

                    section(classes = "bento__cell bento__cell--stat") {
                        statCard(
                            label = "Critical open",
                            value = criticalOpen.toString(),
                            meta = "security keys or missing values",
                            flag = if (criticalOpen > 0) "security" else "none",
                            tone = if (criticalOpen > 0) "critical" else "plain",
                        )
                    }

                    section(classes = "bento__cell bento__cell--stat") {
                        statCard(
                            label = "Acknowledged",
                            value = acknowledged.toString(),
                            meta = "$accepted accepted into baselines",
                            flag = "operator decisions",
                        )
                    }

                    section(classes = "bento__cell bento__cell--wide") {
                        sectionHeader("Open findings by severity", "run #${latest.id}")
                        if (severityCounts.isEmpty()) {
                            p(classes = "note") { +"No open findings in this run." }
                        } else {
                            chartFigure(
                                src = "/charts/severity.svg?run=${latest.id}",
                                caption = "Open drift items in the latest run, grouped by severity.",
                                altText = "Bar chart of open drift items by severity in the latest audit run.",
                            )
                        }
                    }

                    section(classes = "bento__cell bento__cell--wide") {
                        sectionHeader("Recent audit runs", "newest first")
                        table(classes = "table table--tight") {
                            thead {
                                tr {
                                    th { +"Run" }
                                    th { +"Started (UTC)" }
                                    th { +"Trigger" }
                                    th(classes = "num") { +"Hosts" }
                                    th(classes = "num") { +"Drift" }
                                }
                            }
                            tbody {
                                recentRuns.forEach { run ->
                                    tr {
                                        td {
                                            a(classes = "link", href = "/audits/${run.id}") { +"#${run.id}" }
                                        }
                                        td { +Fmt.short(run.startedAt) }
                                        td { +run.triggeredBy }
                                        td(classes = "num") { +run.hostsChecked.toString() }
                                        td(classes = "num") { +run.driftCount.toString() }
                                    }
                                }
                            }
                        }
                    }
                }

                section(classes = "block") {
                    sectionHeader(
                        title = "Attention queue",
                        meta = if (attention.isEmpty()) "nothing open" else "highest severity first",
                    )
                    if (attention.isEmpty()) {
                        emptyState(
                            title = "No open findings",
                            body = "Every host matched its baseline in the latest run. Acknowledge or accept findings to keep this queue empty.",
                            actionHref = "/drift",
                            actionLabel = "Open the drift report",
                        )
                    } else {
                        table(classes = "table") {
                            thead {
                                tr {
                                    th { +"Host" }
                                    th { +"Key" }
                                    th { +"Recorded" }
                                    th { +"Baseline" }
                                    th { +"Severity" }
                                    th { +"Status" }
                                    th { +"" }
                                }
                            }
                            tbody {
                                attention.forEach { item ->
                                    tr {
                                        td {
                                            a(classes = "link", href = "/hosts/${item.hostId}") { +item.hostname }
                                            span(classes = "cell-sub") { +item.groupName }
                                        }
                                        td(classes = "mono") { +item.key }
                                        td(classes = "mono") {
                                            +if (item.actualValue == null) "missing" else item.actualValue
                                        }
                                        td(classes = "mono") { +item.expectedValue }
                                        td { severityBadge(item.severity) }
                                        td { statusBadge(item.status) }
                                        td(classes = "row-action") {
                                            a(classes = "btn btn--secondary btn--sm", href = "/drift/${item.id}") {
                                                +"Review"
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
    }
}
