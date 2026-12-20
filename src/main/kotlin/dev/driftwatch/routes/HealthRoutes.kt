package dev.driftwatch.routes

import io.ktor.http.ContentType
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.healthRoutes() {
    // Liveness probe: the one unauthenticated, data-free endpoint besides the sign-in screen.
    get("/healthz") {
        call.respondText("ok", ContentType.Text.Plain)
    }
}
