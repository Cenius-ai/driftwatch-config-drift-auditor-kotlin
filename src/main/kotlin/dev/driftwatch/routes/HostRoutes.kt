package dev.driftwatch.routes

import dev.driftwatch.auth.form
import dev.driftwatch.web.hiddenField
import kotlinx.html.id
import dev.driftwatch.AppServices
import dev.driftwatch.model.ValueKind
import dev.driftwatch.web.Fmt
import dev.driftwatch.web.appShell
import dev.driftwatch.web.badge
import dev.driftwatch.web.definitionRow
import dev.driftwatch.web.detailHeader
import dev.driftwatch.web.emptyState
import dev.driftwatch.web.fieldError
import dev.driftwatch.web.fieldLabel
import dev.driftwatch.web.flashBanner
import dev.driftwatch.web.hostList
import dev.driftwatch.web.kindTag
import dev.driftwatch.web.paneHead
import dev.driftwatch.web.sectionHeader
import dev.driftwatch.web.severityBadge
import dev.driftwatch.web.statusBadge
import dev.driftwatch.web.textInput
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.time.Instant
import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.input
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.FlowContent
import kotlinx.html.form
import kotlinx.html.InputType
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.li
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul

private val operatingSystems = listOf(
    "Ubuntu 24.04 LTS",
    "Ubuntu 22.04 LTS",
    "Debian 12",
    "Debian 11",
    "Amazon Linux 2023",
)

private val hostnamePattern = Regex("^[a-z0-9][a-z0-9.-]{1,62}$")
private val addressPattern = Regex("^[0-9a-fA-F:.]{3,45}$")
private val agentPattern = Regex("^[0-9][0-9A-Za-z.+-]{0,19}$")

fun Route.hostRoutes(services: AppServices) {
    get("/hosts") {
        val ctx = call.shellContext(services, "hosts")
        val search = call.queryText("q")
        val hosts = services.hosts.list(search = search)
        val groups = services.hosts.groups()

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Host inventory",
                listPaneLabel = "Enrolled hosts",
                listPane = {
                    paneHead("Host inventory", "${hosts.size} hosts · ${groups.size} groups")
                    form(method = FormMethod.get, action = "/hosts", classes = "filter-form filter-form--slim") {
                        div(classes = "field") {
                            fieldLabel("q", "Search hostname or OS")
                            input(type = InputType.search, classes = "input") {
                                id = "q"
                                name = "q"
                                value = search.orEmpty()
                                attributes["maxlength"] = "64"
                                placeholder = "edge-fra"
                            }
                        }
                        button(type = ButtonType.submit, classes = "btn btn--secondary btn--sm") { +"Search" }
                    }
                    hostList(hosts, selectedId = null, now = ctx.now)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"fleet · inventory" }
                        h1(classes = "page-head__title") { +"Host inventory" }
                        p(classes = "page-head__subtitle") {
                            +"${hosts.size} hosts enrolled by the Driftwatch agent, grouped by the baseline that applies to them."
                        }
                    }
                    div(classes = "page-head__actions") {
                        a(classes = "btn btn--primary", href = "/hosts/new") { +"Enrol host" }
                    }
                }
                call.flash()?.let { flashBanner(it.message, it.tone) }

                sectionHeader("Inventory", if (search != null) "filtered by \"$search\"" else "all host groups")
                if (hosts.isEmpty()) {
                    emptyState(
                        title = if (search != null) "No hosts match \"$search\"" else "No hosts enrolled yet",
                        body = if (search != null) {
                            "Clear the search to see the whole inventory."
                        } else {
                            "Enrol a host to start comparing it with its group baseline."
                        },
                        actionHref = if (search != null) "/hosts" else "/hosts/new",
                        actionLabel = if (search != null) "Clear search" else "Enrol host",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Host" }
                                th { +"Group" }
                                th { +"OS" }
                                th { +"Address" }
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
                                    td {
                                        a(classes = "link mono", href = "/hosts/${host.id}") { +host.hostname }
                                    }
                                    td {
                                        a(classes = "link", href = "/groups/${host.groupId}") { +host.groupName }
                                    }
                                    td { +host.os }
                                    td(classes = "mono") { +host.ipAddress }
                                    td(classes = "mono") { +host.agentVersion }
                                    td {
                                        badge(
                                            host.status,
                                            if (host.status == "online") "status-online" else "status-stale",
                                        )
                                    }
                                    td {
                                        +Fmt.relative(host.lastSeenAt, ctx.now)
                                        span(classes = "cell-sub mono") { +Fmt.timestamp(host.lastSeenAt) }
                                    }
                                    td(classes = "num") { +host.driftCount.toString() }
                                    td(classes = "row-action") {
                                        a(classes = "btn btn--secondary btn--sm", href = "/hosts/${host.id}") { +"Open" }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    get("/hosts/new") {
        val ctx = call.shellContext(services, "hosts")
        val groups = services.hosts.groups()
        val hosts = services.hosts.list()

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Enrol host",
                listPaneLabel = "Enrolled hosts",
                listPane = {
                    paneHead("Host inventory", "${hosts.size} hosts")
                    hostList(hosts, selectedId = null, now = ctx.now)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"fleet · enrolment" }
                        h1(classes = "page-head__title") { +"Enrol a host" }
                        p(classes = "page-head__subtitle") {
                            +"The host is recorded against a group baseline, so the next audit compares it immediately."
                        }
                    }
                }
                enrollForm(ctx.csrfToken, groups = groups, values = emptyMap(), errors = emptyMap())
            }
        }
    }

    post("/hosts") {
        val ctx = call.shellContext(services, "hosts")
        val groups = services.hosts.groups()
        val typedHostname = call.formValue("hostname", 63)
        val hostname = typedHostname.lowercase()
        val groupId = call.form()["groupId"]?.toLongOrNull()
        val os = call.formValue("os", 80)
        val ipAddress = call.formValue("ipAddress", 45)
        val agentVersion = call.formValue("agentVersion", 32).ifBlank { "1.8.2" }
        val values = mapOf(
            "hostname" to typedHostname,
            "groupId" to (groupId?.toString() ?: ""),
            "os" to os,
            "ipAddress" to ipAddress,
            "agentVersion" to agentVersion,
        )

        val errors = mutableMapOf<String, String>()
        if (!hostnamePattern.matches(hostname)) {
            errors["hostname"] = "Use 2-63 lowercase characters, digits, dots or dashes."
        } else if (services.hosts.existsByHostname(hostname)) {
            errors["hostname"] = "That hostname is already enrolled."
        }
        if (groupId == null || services.hosts.groupById(groupId) == null) {
            errors["groupId"] = "Pick the host group whose baseline applies."
        }
        if (os !in operatingSystems) {
            errors["os"] = "Pick one of the supported operating systems."
        }
        if (!addressPattern.matches(ipAddress)) {
            errors["ipAddress"] = "Enter an IPv4 or IPv6 address."
        }
        if (!agentPattern.matches(agentVersion)) {
            errors["agentVersion"] = "Version like 1.8.2."
        }

        if (errors.isNotEmpty()) {
            call.respondHtml(HttpStatusCode.BadRequest) {
                appShell(
                    ctx = ctx,
                    title = "Enrol host",
                    listPaneLabel = "Enrolled hosts",
                    listPane = {
                        paneHead("Host inventory", "${services.hosts.count()} hosts")
                        hostList(services.hosts.list(), selectedId = null, now = ctx.now)
                    },
                ) {
                    div(classes = "page-head") {
                        div(classes = "page-head__text") {
                            span(classes = "page-head__eyebrow") { +"fleet · enrolment" }
                            h1(classes = "page-head__title") { +"Enrol a host" }
                            p(classes = "page-head__subtitle") { +"Fix the highlighted fields and submit again." }
                        }
                    }
                    flashBanner("The host was not enrolled — check the fields below.", "error")
                    enrollForm(ctx.csrfToken, groups = groups, values = values, errors = errors)
                }
            }
            return@post
        }

        val now = Instant.now(services.clock)
        val hostId = services.hosts.create(
            hostname = hostname,
            groupId = checkNotNull(groupId),
            os = os,
            ipAddress = ipAddress,
            agentVersion = agentVersion,
            status = "online",
            lastSeenAt = now,
            createdAt = now,
        )
        services.hosts.copyBaselineAsRecorded(hostId, groupId, now)
        call.respondRedirect("/hosts/$hostId?flash=HOST_CREATED")
    }

    get("/hosts/{id}") {
        val ctx = call.shellContext(services, "hosts")
        val id = call.pathId() ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Host not found", "That host is not in the inventory.",
        )
        val host = services.hosts.byId(id) ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Host not found", "That host is not in the inventory.",
        )
        val values = services.hosts.valuesForHost(host.id)
        val baselines = services.baselines.all(host.groupId)
        val history = services.drift.forHost(host.id)
        val allHosts = services.hosts.list()

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = host.hostname,
                listPaneLabel = "Enrolled hosts",
                listPane = {
                    paneHead("Host inventory", "${allHosts.size} hosts")
                    hostList(allHosts, selectedId = host.id, now = ctx.now)
                },
            ) {
                call.flash()?.let { flashBanner(it.message, it.tone) }
                detailHeader(
                    title = host.hostname,
                    subtitle = "${host.groupName} · ${host.os} · ${host.ipAddress}",
                ) {
                    badge(host.status, if (host.status == "online") "status-online" else "status-stale")
                    a(classes = "btn btn--secondary btn--sm", href = "/groups/${host.groupId}") { +"Group baseline" }
                }

                div(classes = "split") {
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Host facts" }
                        definitionRow("Host group", host.groupName)
                        definitionRow("Operating system", host.os)
                        definitionRow("Address", host.ipAddress, mono = true)
                        definitionRow("Agent version", host.agentVersion, mono = true)
                        definitionRow("Last check-in", "${Fmt.timestamp(host.lastSeenAt)} (${Fmt.relative(host.lastSeenAt, ctx.now)})")
                    }
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Compliance at a glance" }
                        val recorded = values.associateBy { "${it.kind.name}|${it.key}" }
                        val drifting = baselines.count { baseline ->
                            val actual = recorded["${baseline.kind.name}|${baseline.key}"]?.value
                            actual != baseline.expectedValue
                        }
                        definitionRow("Baseline keys", baselines.size.toString())
                        definitionRow("Keys matching", (baselines.size - drifting).toString())
                        definitionRow("Keys drifting", drifting.toString())
                        if (drifting == 0) {
                            p(classes = "note") { +"This host matches every key in its baseline." }
                        } else {
                            a(classes = "btn btn--secondary btn--sm", href = "/drift") { +"Open the drift report" }
                        }
                    }
                }

                sectionHeader("Baseline vs recorded", "${baselines.size} keys in ${host.groupName}")
                if (baselines.isEmpty()) {
                    emptyState(
                        title = "This group declares no baseline",
                        body = "Add baseline keys for the group so this host can be evaluated.",
                        actionHref = "/baselines/${host.groupId}",
                        actionLabel = "Open baselines",
                    )
                } else {
                    val recorded = values.associateBy { "${it.kind.name}|${it.key}" }
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Kind" }
                                th { +"Key" }
                                th { +"Baseline" }
                                th { +"Recorded" }
                                th { +"Result" }
                            }
                        }
                        tbody {
                            baselines.forEach { baseline ->
                                val actual = recorded["${baseline.kind.name}|${baseline.key}"]?.value
                                tr {
                                    td { kindTag(baseline.kind) }
                                    td(classes = "mono") { +baseline.key }
                                    td(classes = "mono") { +baseline.expectedValue }
                                    td(classes = "mono") { +if (actual == null) "missing" else actual }
                                    td {
                                        when {
                                            actual == baseline.expectedValue -> badge("match", "result-match")
                                            actual == null -> badge("missing", "result-missing")
                                            else -> badge("drift", "result-drift")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                sectionHeader("Drift history", "latest audit runs touching this host")
                if (history.isEmpty()) {
                    emptyState(
                        title = "No drift recorded for this host",
                        body = "Every recorded value matched the baseline in the runs kept here.",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Run" }
                                th { +"Recorded (UTC)" }
                                th { +"Key" }
                                th { +"Baseline" }
                                th { +"Value" }
                                th { +"Severity" }
                                th { +"Status" }
                                th { +"" }
                            }
                        }
                        tbody {
                            history.forEach { item ->
                                tr {
                                    td { a(classes = "link", href = "/audits/${item.runId}") { +"#${item.runId}" } }
                                    td { +Fmt.short(item.runStartedAt) }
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
                ul(classes = "bullets bullets--muted") {
                    li { +"Values are recorded by the agent at its last check-in; the audit compares them with the declared baseline." }
                    li { +"Recorded values are stored in UTC and displayed in UTC." }
                }
                p(classes = "note") { +"Values imported: ${values.count { it.kind == ValueKind.PACKAGE }} package keys, ${values.count { it.kind == ValueKind.SETTING }} setting keys." }
            }
        }
    }
}

private fun FlowContent.enrollForm(
    csrfToken: String,
    groups: List<dev.driftwatch.model.HostGroup>,
    values: Map<String, String>,
    errors: Map<String, String>,
) {
    val selectedGroup = values["groupId"]?.toLongOrNull()
    form(method = FormMethod.post, action = "/hosts", classes = "form form--panel") {
        attributes["data-guard"] = "true"
        attributes["data-autofocus-first"] = "true"
        hiddenField("_csrf", csrfToken)
        div(classes = "field") {
            fieldLabel("hostname", "Hostname", "lowercase, digits, dots and dashes")
            textInput(
                id = "hostname",
                name = "hostname",
                value = values["hostname"].orEmpty(),
                required = true,
                invalid = errors.containsKey("hostname"),
                autocomplete = "off",
                maxLength = 63,
                placeholder = "edge-fra-05",
            )
            fieldError("hostname", errors["hostname"])
        }
        div(classes = "field") {
            fieldLabel("groupId", "Host group")
            select(classes = "input") {
                id = "groupId"
                name = "groupId"
                attributes["required"] = "required"
                if (errors.containsKey("groupId")) attributes["aria-invalid"] = "true"
                groups.forEach { group ->
                    option {
                        value = group.id.toString()
                        if (selectedGroup == group.id) attributes["selected"] = "selected"
                        +"${group.name} (${group.environment})"
                    }
                }
            }
            fieldError("groupId", errors["groupId"])
        }
        div(classes = "field") {
            fieldLabel("os", "Operating system")
            select(classes = "input") {
                id = "os"
                name = "os"
                attributes["required"] = "required"
                if (errors.containsKey("os")) attributes["aria-invalid"] = "true"
                operatingSystems.forEach { os ->
                    option {
                        value = os
                        if (values["os"] == os) attributes["selected"] = "selected"
                        +os
                    }
                }
            }
            fieldError("os", errors["os"])
        }
        div(classes = "field") {
            fieldLabel("ipAddress", "Address", "IPv4 or IPv6")
            textInput(
                id = "ipAddress",
                name = "ipAddress",
                value = values["ipAddress"].orEmpty(),
                required = true,
                invalid = errors.containsKey("ipAddress"),
                autocomplete = "off",
                maxLength = 45,
                placeholder = "10.20.4.15",
            )
            fieldError("ipAddress", errors["ipAddress"])
        }
        div(classes = "field") {
            fieldLabel("agentVersion", "Agent version")
            textInput(
                id = "agentVersion",
                name = "agentVersion",
                value = values["agentVersion"] ?: "1.8.2",
                required = true,
                invalid = errors.containsKey("agentVersion"),
                autocomplete = "off",
                maxLength = 20,
            )
            fieldError("agentVersion", errors["agentVersion"])
        }
        div(classes = "form__actions") {
            button(type = ButtonType.submit, classes = "btn btn--primary") { +"Enrol host" }
            a(classes = "btn btn--ghost", href = "/hosts") { +"Cancel" }
        }
    }
}
