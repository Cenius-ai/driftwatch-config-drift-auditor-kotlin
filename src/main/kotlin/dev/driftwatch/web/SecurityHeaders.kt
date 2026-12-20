package dev.driftwatch.web

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respondText
import kotlinx.html.a
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.p
import kotlinx.html.span

/**
 * Security headers on every response.
 *
 * The UI ships zero inline scripts, inline styles or inline event handlers, so the policy can stay
 * strict (`'self'` only) without breaking anything the app itself renders.
 */
fun Application.configureSecurityHeaders() {
    install(createApplicationPlugin("SecurityHeaders") {
        onCall { call ->
            val headers = call.response.headers
            headers.append("X-Content-Type-Options", "nosniff")
            headers.append("X-Frame-Options", "DENY")
            headers.append("Referrer-Policy", "strict-origin-when-cross-origin")
            headers.append("Permissions-Policy", "geolocation=(), microphone=(), camera=()")
            headers.append("Cross-Origin-Opener-Policy", "same-origin")
            headers.append(
                "Content-Security-Policy",
                listOf(
                    "default-src 'self'",
                    "script-src 'self'",
                    "style-src 'self'",
                    "img-src 'self' data:",
                    "font-src 'self'",
                    "connect-src 'self'",
                    "form-action 'self'",
                    "frame-ancestors 'none'",
                    "base-uri 'none'",
                    "object-src 'none'",
                ).joinToString("; "),
            )
        }
    })
}

/** Generic error pages: the detail goes to the server log, never to the browser. */
suspend fun ApplicationCall.respondErrorPage(
    user: dev.driftwatch.model.User?,
    csrfToken: String,
    status: HttpStatusCode,
    heading: String,
    message: String,
) {
    if (user == null) {
        respondHtml(status) {
            authShell(heading) {
                div(classes = "error-page") {
                    p(classes = "error-page__code") { +status.value.toString() }
                    h2(classes = "error-page__title") { +message }
                    p(classes = "error-page__actions") {
                        a(classes = "btn btn--primary btn--sm", href = "/login") { +"Go to sign in" }
                    }
                }
            }
        }
        return
    }
    respondHtml(status) {
        appShell(
            ctx = ShellContext(
                user = user,
                csrfToken = csrfToken,
                active = "",
                openDrift = 0,
                now = java.time.Instant.now(),
            ),
            title = heading,
        ) {
            div(classes = "detail-head") {
                div(classes = "detail-head__text") {
                    span(classes = "detail-head__eyebrow") { +"error ${status.value}" }
                    h1(classes = "detail-head__title") { +heading }
                    p(classes = "detail-head__subtitle") { +message }
                }
            }
            div(classes = "error-page") {
                p(classes = "error-page__code") { +status.value.toString() }
                p(classes = "error-page__actions") {
                    a(classes = "btn btn--primary btn--sm", href = "/") { +"Back to the dashboard" }
                    a(classes = "btn btn--ghost btn--sm", href = "/drift") { +"Open the drift report" }
                }
            }
        }
    }
}

/** Small helper for plain-text assets (SVG charts) that must never be sniffed as HTML. */
suspend fun ApplicationCall.respondSvg(svg: String) {
    response.headers.append("Cache-Control", "no-store")
    response.headers.append("X-Content-Type-Options", "nosniff")
    respondText(svg, ContentType.Image.SVG, HttpStatusCode.OK)
}
