package dev.driftwatch.web

import dev.driftwatch.model.User
import java.time.Instant
import kotlinx.html.ButtonType
import kotlinx.html.DIV
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.HtmlTagMarker
import kotlinx.html.a
import kotlinx.html.aside
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.figcaption
import kotlinx.html.figure
import kotlinx.html.footer
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.img
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.title
import kotlinx.html.FormMethod

/** Everything the chrome needs to render for the signed-in operator. */
data class ShellContext(
    val user: User,
    val csrfToken: String,
    val active: String,
    val openDrift: Int,
    val now: Instant,
)

private data class NavEntry(val key: String, val href: String, val label: String)

private val navEntries = listOf(
    NavEntry("dashboard", "/", "Dashboard"),
    NavEntry("drift", "/drift", "Drift report"),
    NavEntry("hosts", "/hosts", "Host inventory"),
    NavEntry("groups", "/groups", "Host groups"),
    NavEntry("baselines", "/baselines", "Baselines"),
    NavEntry("audits", "/audits", "Audit runs"),
)

@HtmlTagMarker
private fun HTML.documentHead(title: String) {
    head {
        meta { charset = "utf-8" }
        meta {
            name = "viewport"
            content = "width=device-width, initial-scale=1"
        }
        meta {
            name = "color-scheme"
            content = "light"
        }
        meta {
            name = "description"
            content = "Driftwatch compares enrolled hosts against their declared package and setting baselines."
        }
        title { +"$title · Driftwatch" }
        link(rel = "icon", href = "/static/favicon.svg", type = "image/svg+xml")
        link(rel = "stylesheet", href = "/static/styles.css")
    }
}

@HtmlTagMarker
private fun FlowContent.appScript() {
    script(src = "/static/app.js") {
        attributes["defer"] = "defer"
    }
}

/**
 * The application skeleton: 220px navigation rail, 320px context list, then the working pane.
 * Panes scroll independently on desktop and stack in editorial order on small screens.
 */
@HtmlTagMarker
fun HTML.appShell(
    ctx: ShellContext,
    title: String,
    listPaneLabel: String? = null,
    listPane: (DIV.() -> Unit)? = null,
    content: FlowContent.() -> Unit,
) {
    lang = "en"
    documentHead(title)
    body(classes = "body--app") {
        a(classes = "skip-link", href = "#main") { +"Skip to main content" }
        div(classes = if (listPane == null) "shell shell--two" else "shell") {
            aside(classes = "rail") {
                attributes["aria-label"] = "Primary navigation"
                div(classes = "brand") {
                    img(src = "/static/favicon.svg", alt = "", classes = "brand__mark")
                    div(classes = "brand__text") {
                        span(classes = "brand__name") { +"Driftwatch" }
                        span(classes = "brand__tag") { +"config drift auditor" }
                    }
                }
                nav(classes = "rail__nav") {
                    navEntries.forEach { entry ->
                        val isActive = entry.key == ctx.active
                        a(classes = "rail__link" + if (isActive) " is-active" else "", href = entry.href) {
                            if (isActive) attributes["aria-current"] = "page"
                            span(classes = "rail__label") { +entry.label }
                            if (entry.key == "drift" && ctx.openDrift > 0) {
                                span(classes = "rail__count") {
                                    attributes["aria-label"] = "${ctx.openDrift} open drift items"
                                    +ctx.openDrift.toString()
                                }
                            }
                        }
                    }
                }
                div(classes = "rail__primary") {
                    form(method = FormMethod.post, action = "/audits", classes = "rail__run") {
                        attributes["data-guard"] = "true"
                        hiddenField("_csrf", ctx.csrfToken)
                        button(type = ButtonType.submit, classes = "btn btn--primary btn--block") {
                            +"Run audit"
                        }
                    }
                    p(classes = "rail__hint") { +"Re-evaluates every enrolled host against its group baseline." }
                }
                footer(classes = "rail__foot") {
                    div(classes = "identity") {
                        span(classes = "identity__name") { +ctx.user.displayName }
                        span(classes = "identity__meta") { +"${ctx.user.username} · ${ctx.user.role.lowercase()}" }
                    }
                    form(method = FormMethod.post, action = "/logout", classes = "identity__logout") {
                        hiddenField("_csrf", ctx.csrfToken)
                        button(type = ButtonType.submit, classes = "btn btn--ghost btn--sm") {
                            +"Sign out"
                        }
                    }
                    span(classes = "rail__clock") { +"clock ${Fmt.short(ctx.now)} UTC" }
                }
            }

            if (listPane != null) {
                div(classes = "pane pane--list") {
                    attributes["aria-label"] = listPaneLabel ?: "Context list"
                    listPane()
                }
            }

            main(classes = "pane pane--detail") {
                id = "main"
                attributes["tabindex"] = "-1"
                content()
            }
        }
        appScript()
    }
}

/** Minimal shell for the signed-out screens: brand, one card, no navigation. */
@HtmlTagMarker
fun HTML.authShell(title: String, content: FlowContent.() -> Unit) {
    lang = "en"
    documentHead(title)
    body(classes = "body--auth") {
        a(classes = "skip-link", href = "#main") { +"Skip to main content" }
        main(classes = "auth") {
            id = "main"
            div(classes = "auth__brand") {
                img(src = "/static/favicon.svg", alt = "", classes = "brand__mark")
                div(classes = "brand__text") {
                    span(classes = "brand__name") { +"Driftwatch" }
                    span(classes = "brand__tag") { +"config drift auditor" }
                }
            }
            h1(classes = "auth__title") { +title }
            content()
            p(classes = "auth__foot") {
                +"Driftwatch records what each host actually reports, compares it with the declared baseline, and keeps every operator decision."
            }
        }
        appScript()
    }
}

/** A server-rendered chart image with a caption and an accessible description. */
@HtmlTagMarker
fun FlowContent.chartFigure(src: String, caption: String, altText: String) {
    figure(classes = "chart-figure") {
        img(src = src, alt = altText, classes = "chart-figure__img")
        figcaption(classes = "chart-figure__caption") { +caption }
    }
}
