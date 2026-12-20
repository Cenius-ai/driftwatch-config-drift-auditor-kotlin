package dev.driftwatch.routes

import dev.driftwatch.AppServices
import dev.driftwatch.auth.requireUser
import dev.driftwatch.model.Severity
import dev.driftwatch.web.Charts
import dev.driftwatch.web.respondSvg
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.chartRoutes(services: AppServices) {
    // The drift trend is inline SVG in the page itself; only the severity breakdown is an image.
    get("/charts/severity.svg") {
        // Defence in depth: the gate already requires a session, and the handler re-checks it.
        call.requireUser()
        val runId = call.queryId("run") ?: services.audits.latestCompleted()?.id
        val counts = runId?.let { services.drift.openBySeverity(it) }.orEmpty()
        call.respondSvg(Charts.severitySvg(counts.ifEmpty { Severity.entries.map { it to 0 } }))
    }
}
