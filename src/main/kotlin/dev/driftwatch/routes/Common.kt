package dev.driftwatch.routes

import dev.driftwatch.AppServices
import dev.driftwatch.auth.CsrfTokenKey
import dev.driftwatch.auth.currentUser
import dev.driftwatch.auth.form
import dev.driftwatch.auth.requireUser
import dev.driftwatch.model.AuditRun
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.model.ValueKind
import dev.driftwatch.web.FlashKey
import dev.driftwatch.web.ShellContext
import io.ktor.server.application.ApplicationCall
import java.time.Instant

/** CSRF token for the form field on the current response. */
fun ApplicationCall.csrfToken(): String = attributes.getOrNull(CsrfTokenKey).orEmpty()

/**
 * Rate-limit identity: the forwarding header when a proxy sets one, otherwise the peer address of
 * the connection itself — never a constant, so the per-IP window is real.
 */
fun ApplicationCall.clientKey(): String {
    request.headers["X-Forwarded-For"]?.substringBefore(',')?.trim()?.take(60)
        ?.takeIf { it.isNotEmpty() }
        ?.let { return it }
    request.headers["X-Real-IP"]?.trim()?.take(60)?.takeIf { it.isNotEmpty() }?.let { return it }
    return request.local.remoteHost.take(60).ifEmpty { "unknown-peer" }
}

fun ApplicationCall.shellContext(app: AppServices, active: String): ShellContext {
    val user = requireUser()
    val latest = app.audits.latestCompleted()
    val open = latest?.let { app.drift.countsForRun(it.id)[DriftStatus.OPEN] ?: 0 } ?: 0
    return ShellContext(
        user = user,
        csrfToken = csrfToken(),
        active = active,
        openDrift = open,
        now = Instant.now(app.clock),
    )
}

fun ApplicationCall.latestRun(app: AppServices): AuditRun? = app.audits.latestCompleted()

fun ApplicationCall.flash(): FlashKey? = FlashKey.fromKey(request.queryParameters["flash"])

/** Bounded id parsing: anything that is not a positive Long is simply absent. */
fun ApplicationCall.pathId(name: String = "id"): Long? =
    parameters[name]?.toLongOrNull()?.takeIf { it > 0 }

fun ApplicationCall.queryId(name: String): Long? =
    request.queryParameters[name]?.toLongOrNull()?.takeIf { it > 0 }

/** Query strings are capped and enum filters are validated against a whitelist before any query. */
fun ApplicationCall.queryText(name: String, maxLength: Int = 64): String? =
    request.queryParameters[name]?.trim()?.take(maxLength)?.takeIf { it.isNotEmpty() }

fun ApplicationCall.querySeverity(name: String = "severity"): Severity? =
    request.queryParameters[name]?.uppercase()?.let { raw -> Severity.entries.firstOrNull { it.name == raw } }

fun ApplicationCall.queryStatus(name: String = "status"): DriftStatus? =
    request.queryParameters[name]?.uppercase()?.let { raw -> DriftStatus.entries.firstOrNull { it.name == raw } }

fun ApplicationCall.queryKind(name: String = "kind"): ValueKind? =
    request.queryParameters[name]?.uppercase()?.let { raw -> ValueKind.entries.firstOrNull { it.name == raw } }

/** Form values are allowlisted per field by the handler; this keeps the length cap in one place. */
fun ApplicationCall.formValue(name: String, maxLength: Int = 200): String =
    form()[name].orEmpty().trim().take(maxLength)

fun ApplicationCall.formRaw(name: String, maxLength: Int = 400): String =
    form()[name].orEmpty().take(maxLength)

fun ApplicationCall.isSignedIn(): Boolean = currentUser() != null
