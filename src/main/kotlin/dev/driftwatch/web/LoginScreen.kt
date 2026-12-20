package dev.driftwatch.web

import dev.driftwatch.db.DEMO_EMAIL
import dev.driftwatch.db.DEMO_PASSWORD
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.HtmlTagMarker
import kotlinx.html.id
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.input
import kotlinx.html.p
import kotlinx.html.InputType

/**
 * The sign-in screen. Rendered by `GET /login` and by the auth gate at `GET /`, so the product's
 * front door is always a real HTML page (HTTP 200) instead of an empty redirect.
 */
@HtmlTagMarker
fun HTML.loginScreen(
    csrfToken: String,
    next: String? = null,
    expired: Boolean = false,
    flash: FlashKey? = null,
    error: String? = null,
    identifier: String = "",
) {
    authShell("Sign in to Driftwatch") {
        if (expired) flashBanner("That session has expired. Sign in to continue.", "warn")
        flash?.let { flashBanner(it.message, it.tone) }
        loginForm(csrfToken, next, error, identifier)
    }
}

suspend fun ApplicationCall.respondLoginScreen(
    csrfToken: String,
    next: String? = null,
    expired: Boolean = false,
    flash: FlashKey? = null,
    error: String? = null,
    identifier: String = "",
    status: HttpStatusCode = HttpStatusCode.OK,
) {
    respondHtml(status) {
        loginScreen(csrfToken, next, expired, flash, error, identifier)
    }
}

@HtmlTagMarker
private fun FlowContent.loginForm(
    csrfToken: String,
    next: String?,
    error: String?,
    identifier: String,
) {
    if (error != null) flashBanner(error, "error")
    form(method = FormMethod.post, action = "/login", classes = "form") {
        attributes["data-guard"] = "true"
        attributes["data-autofocus-first"] = "true"
        hiddenField("_csrf", csrfToken)
        if (next != null) hiddenField("next", next)
        div(classes = "field") {
            fieldLabel("identifier", "Username or email")
            textInput(
                id = "identifier",
                name = "identifier",
                value = identifier,
                required = true,
                invalid = error != null,
                autocomplete = "username",
                maxLength = 190,
            )
        }
        div(classes = "field") {
            fieldLabel("password", "Password")
            div(classes = "field__with-action") {
                input(type = InputType.password, classes = "input") {
                    id = "password"
                    name = "password"
                    attributes["required"] = "required"
                    attributes["autocomplete"] = "current-password"
                    attributes["maxlength"] = "200"
                }
                button(type = ButtonType.button, classes = "btn btn--ghost btn--sm field__action") {
                    attributes["data-toggle-password"] = "password"
                    attributes["aria-controls"] = "password"
                    attributes["aria-pressed"] = "false"
                    +"Show"
                }
            }
        }
        button(type = ButtonType.submit, classes = "btn btn--primary btn--block") { +"Sign in" }
    }
    div(classes = "demo") {
        p(classes = "demo__title") { +"Demo account" }
        p(classes = "demo__cred") { code { +"Demo: $DEMO_EMAIL / $DEMO_PASSWORD" } }
        button(type = ButtonType.button, classes = "btn btn--secondary btn--sm") {
            attributes["data-demo-login"] = "true"
            attributes["data-demo-email"] = DEMO_EMAIL
            attributes["data-demo-password"] = DEMO_PASSWORD
            +"Use the demo account"
        }
    }
    p(classes = "auth__alt") {
        +"Operator accounts are provisioned by whoever deploys Driftwatch; the seed ships the demo account shown above."
    }
}
