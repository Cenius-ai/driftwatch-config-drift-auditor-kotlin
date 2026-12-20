package dev.driftwatch

import dev.driftwatch.auth.AttemptLimiter
import dev.driftwatch.auth.AuthService
import dev.driftwatch.auth.CsrfService
import dev.driftwatch.auth.PasswordHasher
import dev.driftwatch.auth.SessionService
import dev.driftwatch.auth.configureAuthGate
import dev.driftwatch.auth.configureCsrfGuard
import dev.driftwatch.auth.configureFormParsing
import dev.driftwatch.auth.CsrfTokenKey
import dev.driftwatch.auth.currentUser
import dev.driftwatch.config.AppConfig
import dev.driftwatch.config.AppConfigLoader
import dev.driftwatch.config.ConfigException
import dev.driftwatch.db.Db
import dev.driftwatch.db.Schema
import dev.driftwatch.db.Seed
import dev.driftwatch.repo.AuditRepo
import dev.driftwatch.repo.BaselineRepo
import dev.driftwatch.repo.DriftRepo
import dev.driftwatch.repo.HostRepo
import dev.driftwatch.repo.UserRepo
import dev.driftwatch.routes.auditRoutes
import dev.driftwatch.routes.authRoutes
import dev.driftwatch.routes.baselineRoutes
import dev.driftwatch.routes.chartRoutes
import dev.driftwatch.routes.csrfToken
import dev.driftwatch.routes.dashboardRoutes
import dev.driftwatch.routes.driftRoutes
import dev.driftwatch.routes.groupRoutes
import dev.driftwatch.routes.healthRoutes
import dev.driftwatch.routes.hostRoutes
import dev.driftwatch.service.AuditService
import dev.driftwatch.service.OperatorActions
import dev.driftwatch.service.TrendService
import dev.driftwatch.web.configureSecurityHeaders
import dev.driftwatch.web.respondErrorPage
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.routing.route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import java.time.Clock
import org.slf4j.event.Level

/**
 * Two entry modes from the same artifact:
 *  - `DRIFTWATCH_SEED_ONLY=1` creates the schema and seeds the demo estate, then exits without ever
 *    binding the HTTP port (used by install.sh and CI);
 *  - the default mode boots the server on 0.0.0.0:$PORT.
 */
fun main() {
    val config = try {
        AppConfigLoader.load()
    } catch (failure: ConfigException) {
        // Fail fast and loud: an unusable security setting must never fall back to a default.
        System.err.println("Driftwatch cannot start: ${failure.message}")
        kotlin.system.exitProcess(1)
    }
    if (System.getenv("DRIFTWATCH_SEED_ONLY") == "1") {
        val services = buildServices(config)
        val summary = services.seedSummary
        println(
            "Driftwatch seed complete: ${summary.users} users, ${summary.hosts} hosts, " +
                "${summary.runs} audit runs, ${summary.driftItems} drift items (no server started)",
        )
        services.db.close()
        return
    }

    val server = embeddedServer(Netty, port = config.port, host = "0.0.0.0") { module(config) }
    println("Driftwatch is listening on http://0.0.0.0:${config.port} (APP_ENV=${config.appEnv})")
    server.start(wait = true)
}

/**
 * Builds the service graph, creates the schema and seeds the demo estate.
 *
 * Kept separate from [configure] so tests can build the same graph against an in-memory H2 file and
 * drive the real HTTP application with it.
 */
fun buildServices(config: AppConfig, clock: Clock = Clock.systemUTC(), hasher: PasswordHasher = PasswordHasher()): AppServices {
    val db = Db(config.databaseUrl)
    Schema.create(db)

    val users = UserRepo(db)
    val hosts = HostRepo(db)
    val baselines = BaselineRepo(db)
    val drift = DriftRepo(db)
    val audits = AuditRepo(db)
    val auditService = AuditService(db, clock, drift)
    val sessions = SessionService(config.sessionSecret, config.sessionTtlSeconds, clock)
    val csrf = CsrfService(config.sessionSecret)
    // Two independent throttle windows: five failed attempts per client address and per identifier.
    val ipLimiter = AttemptLimiter(config.loginRateLimit, config.loginRateWindowSeconds, clock)
    val identifierLimiter = AttemptLimiter(config.loginRateLimit, config.loginRateWindowSeconds, clock)

    val services = AppServices(
        config = config,
        db = db,
        clock = clock,
        hasher = hasher,
        users = users,
        hosts = hosts,
        baselines = baselines,
        drift = drift,
        audits = audits,
        sessions = sessions,
        csrf = csrf,
        auth = AuthService(users, hasher, ipLimiter, identifierLimiter),
        auditService = auditService,
        trends = TrendService(db, hosts),
        operatorActions = OperatorActions(db, drift, baselines, clock),
        seed = Seed(db, hasher, clock, users, hosts, baselines, audits, drift, auditService),
    )
    if (config.seedData) services.seedIfEmpty()
    return services
}

fun Application.module(config: AppConfig = AppConfigLoader.load()): AppServices {
    val services = buildServices(config)
    configure(services)
    return services
}

/** Installs plugins in dependency order and mounts every route. */
fun Application.configure(services: AppServices) {
    val config = services.config
    monitor.subscribe(ApplicationStopped) { services.db.close() }

    // Ordered: headers on every response, then request parsing, then the CSRF guard (it issues the
    // token the sign-in screen renders), then the deny-by-default auth gate.
    configureSecurityHeaders()
    configureFormParsing()
    configureCsrfGuard(services.csrf, config)
    configureAuthGate(config, services.sessions, services.users)

    install(CallLogging) {
        level = Level.INFO
        filter { call -> !call.request.path().startsWith("/static/") }
        format { call ->
            val status = call.response.status()?.value ?: 0
            "${call.request.httpMethod.value} ${call.request.path()} -> $status"
        }
    }

    install(AutoHeadResponse)

    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.application.log.error("unhandled failure at ${call.request.path()}", cause)
            call.respondErrorPage(
                user = call.currentUser(),
                csrfToken = call.csrfToken(),
                status = HttpStatusCode.InternalServerError,
                heading = "Unexpected error",
                message = "Something went wrong while building this page. The failure was logged for the operator.",
            )
        }
    }

    routing {
        staticResources("/static", "static")
        healthRoutes()
        authRoutes(services)
        dashboardRoutes(services)
        driftRoutes(services)
        hostRoutes(services)
        groupRoutes(services)
        baselineRoutes(services)
        auditRoutes(services)
        chartRoutes(services)

        // Anything unknown renders the in-app 404 instead of an empty response.
        route("{...}") {
            get { call.respondMissingPage() }
            post { call.respondMissingPage() }
            put { call.respondMissingPage() }
            delete { call.respondMissingPage() }
        }
    }
}

/**
 * Terminal handler for any path that matched no route. Renders the in-app 404 rather than an empty
 * body, and never leaks routing details.
 */
private suspend fun ApplicationCall.respondMissingPage() {
    respondErrorPage(
        user = currentUser(),
        csrfToken = attributes.getOrNull(CsrfTokenKey).orEmpty(),
        status = HttpStatusCode.NotFound,
        heading = "Page not found",
        message = "We could not find that page in this workspace.",
    )
}
