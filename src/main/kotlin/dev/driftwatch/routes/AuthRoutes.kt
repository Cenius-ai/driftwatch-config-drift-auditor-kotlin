package dev.driftwatch.routes

import dev.driftwatch.AppServices
import dev.driftwatch.auth.LoginOutcome
import dev.driftwatch.auth.form
import dev.driftwatch.auth.clearedSessionCookie
import dev.driftwatch.auth.safeNextPath
import dev.driftwatch.auth.sessionCookie
import dev.driftwatch.web.FlashKey
import dev.driftwatch.web.respondLoginScreen
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.authRoutes(services: AppServices) {
    get("/login") {
        val next = safeNextPath(call.request.queryParameters["next"])
        val expired = call.request.queryParameters["expired"] == "1"
        val flash = FlashKey.fromKey(call.request.queryParameters["flash"])
        call.respondLoginScreen(csrfToken = call.csrfToken(), next = next, expired = expired, flash = flash)
    }

    post("/login") {
        val form = call.form()
        val identifier = form["identifier"].orEmpty().trim().take(190)
        val password = form["password"].orEmpty().take(200)
        val next = safeNextPath(form["next"])

        when (val outcome = services.auth.login(identifier, password, call.clientKey())) {
            is LoginOutcome.Success -> {
                call.response.cookies.append(
                    sessionCookie(
                        services.sessions.issue(outcome.user.id),
                        services.config,
                        services.config.sessionTtlSeconds,
                    ),
                )
                call.respondRedirect(next ?: "/")
            }

            is LoginOutcome.Rejected -> call.respondLoginScreen(
                csrfToken = call.csrfToken(),
                next = next,
                error = outcome.message,
                identifier = identifier,
                status = HttpStatusCode.Unauthorized,
            )

            is LoginOutcome.Throttled -> {
                call.response.headers.append("Retry-After", services.config.loginRateWindowSeconds.toString())
                call.respondLoginScreen(
                    csrfToken = call.csrfToken(),
                    next = next,
                    error = outcome.message,
                    identifier = identifier,
                    status = HttpStatusCode.TooManyRequests,
                )
            }
        }
    }

    post("/logout") {
        call.response.cookies.append(clearedSessionCookie(services.config))
        call.respondRedirect("/login?flash=SIGNED_OUT")
    }
}
