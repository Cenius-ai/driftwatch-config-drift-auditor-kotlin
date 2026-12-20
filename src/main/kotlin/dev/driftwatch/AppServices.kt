package dev.driftwatch

import dev.driftwatch.auth.AttemptLimiter
import dev.driftwatch.auth.AuthService
import dev.driftwatch.auth.CsrfService
import dev.driftwatch.auth.PasswordHasher
import dev.driftwatch.auth.SessionService
import dev.driftwatch.config.AppConfig
import dev.driftwatch.db.Db
import dev.driftwatch.db.Seed
import dev.driftwatch.db.SeedSummary
import dev.driftwatch.repo.AuditRepo
import dev.driftwatch.repo.BaselineRepo
import dev.driftwatch.repo.DriftRepo
import dev.driftwatch.repo.HostRepo
import dev.driftwatch.repo.UserRepo
import dev.driftwatch.service.AuditService
import dev.driftwatch.service.TrendService
import java.time.Clock

/**
 * Application wiring. Everything is constructor-injected from here so tests can build the same
 * graph against an in-memory database without touching global state.
 */
class AppServices(
    val config: AppConfig,
    val db: Db,
    val clock: Clock,
    val hasher: PasswordHasher,
    val users: UserRepo,
    val hosts: HostRepo,
    val baselines: BaselineRepo,
    val drift: DriftRepo,
    val audits: AuditRepo,
    val sessions: SessionService,
    val csrf: CsrfService,
    val auth: AuthService,
    val auditService: AuditService,
    val trends: TrendService,
    val operatorActions: dev.driftwatch.service.OperatorActions,
    val seed: Seed,
) {
    lateinit var seedSummary: SeedSummary
        private set

    fun seedIfEmpty() {
        seedSummary = seed.ensureSeeded()
    }
}
