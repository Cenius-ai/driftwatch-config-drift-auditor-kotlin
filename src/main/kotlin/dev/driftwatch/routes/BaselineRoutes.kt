package dev.driftwatch.routes

import dev.driftwatch.auth.form
import dev.driftwatch.auth.requireUser
import dev.driftwatch.web.hiddenField
import kotlinx.html.h2
import kotlinx.html.id
import dev.driftwatch.AppServices
import dev.driftwatch.model.ValueKind
import dev.driftwatch.web.Fmt
import dev.driftwatch.web.appShell
import dev.driftwatch.web.emptyState
import dev.driftwatch.web.fieldError
import dev.driftwatch.web.fieldLabel
import dev.driftwatch.web.flashBanner
import dev.driftwatch.web.groupList
import dev.driftwatch.web.kindTag
import dev.driftwatch.web.paneHead
import dev.driftwatch.web.sectionHeader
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
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.FlowContent
import kotlinx.html.form
import kotlinx.html.h1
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

private val baselineKeyPattern = Regex("^[a-z0-9][A-Za-z0-9._-]{1,119}$")

fun Route.baselineRoutes(services: AppServices) {
    get("/baselines") {
        val ctx = call.shellContext(services, "baselines")
        val groups = services.hosts.groups()
        val baselines = services.baselines.all()

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Baselines",
                listPaneLabel = "Host groups",
                listPane = {
                    paneHead("Host groups", "${groups.size} declared")
                    groupList(groups, selectedId = null, now = ctx.now)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"declared state · baselines" }
                        h1(classes = "page-head__title") { +"Baselines" }
                        p(classes = "page-head__subtitle") {
                            +"${baselines.size} package and setting keys across ${groups.size} host groups. Every audit compares recorded values with these."
                        }
                    }
                }
                sectionHeader("All baseline keys", "grouped by host group")
                if (baselines.isEmpty()) {
                    emptyState(
                        title = "No baselines declared",
                        body = "Pick a host group and add the keys it must match.",
                        actionHref = "/groups",
                        actionLabel = "Open host groups",
                    )
                } else {
                    table(classes = "table") {
                        thead {
                            tr {
                                th { +"Group" }
                                th { +"Kind" }
                                th { +"Key" }
                                th { +"Expected value" }
                                th { +"Updated" }
                                th { +"" }
                            }
                        }
                        tbody {
                            baselines.forEach { baseline ->
                                tr {
                                    td { a(classes = "link", href = "/baselines/${baseline.groupId}") { +baseline.groupName } }
                                    td { kindTag(baseline.kind) }
                                    td(classes = "mono") { +baseline.key }
                                    td(classes = "mono") { +baseline.expectedValue }
                                    td {
                                        +Fmt.short(baseline.updatedAt)
                                        span(classes = "cell-sub") { +baseline.updatedBy }
                                    }
                                    td(classes = "row-action") {
                                        a(classes = "btn btn--ghost btn--sm", href = "/baselines/${baseline.groupId}") {
                                            +"Manage"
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

    get("/baselines/{groupId}") {
        val ctx = call.shellContext(services, "baselines")
        val groupId = call.parameters["groupId"]?.toLongOrNull()?.takeIf { it > 0 }
            ?: return@get call.respondMissing(
                ctx, HttpStatusCode.NotFound, "Group not found", "That host group does not exist.",
            )
        val group = services.hosts.groupById(groupId) ?: return@get call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Group not found", "That host group does not exist.",
        )
        val groups = services.hosts.groups()
        val baselines = services.baselines.all(group.id)

        call.respondHtml {
            appShell(
                ctx = ctx,
                title = "Baseline · ${group.name}",
                listPaneLabel = "Host groups",
                listPane = {
                    paneHead("Host groups", "${groups.size} declared")
                    groupList(groups, selectedId = group.id, now = ctx.now)
                },
            ) {
                div(classes = "page-head") {
                    div(classes = "page-head__text") {
                        span(classes = "page-head__eyebrow") { +"baseline · ${group.environment}" }
                        h1(classes = "page-head__title") { +group.name }
                        p(classes = "page-head__subtitle") {
                            +"${baselines.size} declared keys · ${Fmt.count(group.hostCount, "host")} measured against them"
                        }
                    }
                    div(classes = "page-head__actions") {
                        a(classes = "btn btn--ghost", href = "/groups/${group.id}") { +"Group overview" }
                    }
                }
                call.flash()?.let { flashBanner(it.message, it.tone) }

                sectionHeader("Declared keys", "add or replace a key below")
                if (baselines.isEmpty()) {
                    emptyState(
                        title = "No keys declared yet",
                        body = "Add the first package or setting key for ${group.name} using the form below.",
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

                div(classes = "panel") {
                    h2(classes = "panel__title") { +"Add or update a baseline key" }
                    p(classes = "note") {
                        +"Saving a key that already exists replaces its expected value. Historical audit runs keep their own values, so the trend chart stays honest."
                    }
                    baselineForm(ctx.csrfToken, group.id, errors = emptyMap(), values = emptyMap())
                }
            }
        }
    }

    post("/baselines/{groupId}") {
        val ctx = call.shellContext(services, "baselines")
        val groupId = call.parameters["groupId"]?.toLongOrNull()?.takeIf { it > 0 }
            ?: return@post call.respondMissing(
                ctx, HttpStatusCode.NotFound, "Group not found", "That host group does not exist.",
            )
        val group = services.hosts.groupById(groupId) ?: return@post call.respondMissing(
            ctx, HttpStatusCode.NotFound, "Group not found", "That host group does not exist.",
        )
        val kind = ValueKind.entries.firstOrNull { it.name == call.formValue("kind", 16).uppercase() }
        val key = call.formValue("key", 120)
        val expectedValue = call.formValue("expectedValue", 400)
        val values = mapOf(
            "kind" to (kind?.name ?: ""),
            "key" to key,
            "expectedValue" to expectedValue,
        )
        val errors = mutableMapOf<String, String>()
        if (kind == null) errors["kind"] = "Choose whether this is a package or a setting key."
        if (!baselineKeyPattern.matches(key)) {
            errors["key"] = "Use 2-120 characters: letters, digits, dot, dash or underscore."
        }
        if (expectedValue.length < 1) {
            errors["expectedValue"] = "Enter the expected value for this key."
        }

        if (errors.isNotEmpty()) {
            call.respondHtml(HttpStatusCode.BadRequest) {
                appShell(
                    ctx = ctx,
                    title = "Baseline · ${group.name}",
                    listPaneLabel = "Host groups",
                    listPane = {
                        paneHead("Host groups", "${services.hosts.groups().size} declared")
                        groupList(services.hosts.groups(), selectedId = group.id, now = ctx.now)
                    },
                ) {
                    div(classes = "page-head") {
                        div(classes = "page-head__text") {
                            span(classes = "page-head__eyebrow") { +"baseline · ${group.environment}" }
                            h1(classes = "page-head__title") { +group.name }
                            p(classes = "page-head__subtitle") { +"Fix the highlighted fields and save again." }
                        }
                    }
                    flashBanner("The baseline key was not saved — check the fields below.", "error")
                    div(classes = "panel") {
                        h2(classes = "panel__title") { +"Add or update a baseline key" }
                        baselineForm(ctx.csrfToken, group.id, errors = errors, values = values)
                    }
                }
            }
            return@post
        }

        val user = call.requireUser()
        services.baselines.upsert(
            groupId = group.id,
            kind = checkNotNull(kind),
            key = key,
            expectedValue = expectedValue,
            updatedBy = user.username,
            updatedAt = Instant.now(services.clock),
        )
        call.respondRedirect("/baselines/${group.id}?flash=BASELINE_SAVED")
    }
}

private fun FlowContent.baselineForm(
    csrfToken: String,
    groupId: Long,
    errors: Map<String, String>,
    values: Map<String, String>,
) {
    form(method = FormMethod.post, action = "/baselines/$groupId", classes = "form form--panel") {
        attributes["data-guard"] = "true"
        hiddenField("_csrf", csrfToken)
        div(classes = "field") {
            fieldLabel("kind", "Value kind")
            select(classes = "input") {
                id = "kind"
                name = "kind"
                ValueKind.entries.forEach { kind ->
                    option {
                        value = kind.name
                        if (values["kind"] == kind.name) attributes["selected"] = "selected"
                        +kind.name.lowercase()
                    }
                }
            }
            fieldError("kind", errors["kind"])
        }
        div(classes = "field") {
            fieldLabel("key", "Key", "package name or setting path")
            textInput(
                id = "key",
                name = "key",
                value = values["key"].orEmpty(),
                required = true,
                invalid = errors.containsKey("key"),
                autocomplete = "off",
                maxLength = 120,
                placeholder = "security.ssh.permit_root_login",
            )
            fieldError("key", errors["key"])
        }
        div(classes = "field") {
            fieldLabel("expectedValue", "Expected value")
            textInput(
                id = "expectedValue",
                name = "expectedValue",
                value = values["expectedValue"].orEmpty(),
                required = true,
                invalid = errors.containsKey("expectedValue"),
                autocomplete = "off",
                maxLength = 400,
                placeholder = "no",
            )
            fieldError("expectedValue", errors["expectedValue"])
        }
        div(classes = "form__actions") {
            button(type = ButtonType.submit, classes = "btn btn--primary") { +"Save baseline key" }
        }
    }
}
