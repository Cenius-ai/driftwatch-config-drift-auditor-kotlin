package dev.driftwatch.db

import dev.driftwatch.auth.PasswordHasher
import dev.driftwatch.model.Baseline
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.HostGroup
import dev.driftwatch.model.HostRow
import dev.driftwatch.model.Severity
import dev.driftwatch.model.ValueKind
import dev.driftwatch.repo.AuditRepo
import dev.driftwatch.repo.BaselineRepo
import dev.driftwatch.repo.DriftRepo
import dev.driftwatch.repo.HostRepo
import dev.driftwatch.repo.NewDrift
import dev.driftwatch.repo.UserRepo
import dev.driftwatch.service.AuditService
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory

const val DEMO_EMAIL = "cenius@cenius.ai"
const val DEMO_USERNAME = "cenius"
const val DEMO_PASSWORD = "cenius"
const val TEAMMATE_EMAIL = "mira.okafor@driftwatch.dev"
const val TEAMMATE_USERNAME = "mira"
const val TEAMMATE_PASSWORD = "driftwatch"

/**
 * Builds the demo estate: host groups with declared baselines, an enrolled host inventory,
 * weekly audit history and one live audit run with real drift in it.
 *
 * Idempotent: reference data is only written when the inventory is empty, and the demo accounts
 * are provisioned per-user so a partially seeded database still ends up usable.
 */
class Seed(
    private val db: Db,
    private val hasher: PasswordHasher,
    private val clock: Clock,
    private val userRepo: UserRepo,
    private val hostRepo: HostRepo,
    private val baselineRepo: BaselineRepo,
    private val auditRepo: AuditRepo,
    private val driftRepo: DriftRepo,
    private val auditService: AuditService,
) {
    private val log = LoggerFactory.getLogger(Seed::class.java)

    fun ensureSeeded(): SeedSummary {
        ensureAccounts()
        val alreadySeeded = hostRepo.count() > 0
        if (!alreadySeeded) {
            seedEstate()
            seedHistory()
            // The live run captures the estate exactly as seeded, so the report shows the real
            // drift rather than the newest synthetic history point.
            auditService.runAudit("setup")
        } else if (auditRepo.latestCompleted() == null) {
            auditService.runAudit("setup")
        }
        if (!alreadySeeded) acknowledgeTwoFindings()
        val summary = SeedSummary(
            seeded = !alreadySeeded,
            users = userRepo.count(),
            hosts = hostRepo.count(),
            runs = auditRepo.count(),
            driftItems = driftRepo.count(),
        )
        if (!alreadySeeded) {
            log.info(
                "demo estate seeded: {} users, {} hosts, {} audit runs, {} drift items",
                summary.users, summary.hosts, summary.runs, summary.driftItems,
            )
        }
        return summary
    }

    private fun ensureAccounts() {
        provision(DEMO_EMAIL, DEMO_USERNAME, "Cenius Operator", DEMO_PASSWORD)
        provision(TEAMMATE_EMAIL, TEAMMATE_USERNAME, "Mira Okafor", TEAMMATE_PASSWORD)
    }

    private fun provision(email: String, username: String, displayName: String, password: String) {
        if (userRepo.existsByEmailOrUsername(email, username)) return
        userRepo.create(
            email = email,
            username = username,
            displayName = displayName,
            passwordHash = hasher.hash(password),
            role = dev.driftwatch.model.ROLE_OPERATOR,
            createdAt = Instant.now(clock),
        )
    }

    private fun seedEstate() {
        val now = Instant.now(clock)
        val groups = groupSpecs.associate { spec ->
            val id = db.read { connection ->
                connection.insert(
                    "INSERT INTO host_groups (group_name, slug, environment, description) VALUES (?, ?, ?, ?)",
                    spec.name, spec.slug, spec.environment, spec.description,
                )
            }
            spec.slug to id
        }

        val baselineIds = mutableMapOf<Long, MutableList<Baseline>>()
        for (spec in groupSpecs) {
            val groupId = groups.getValue(spec.slug)
            for ((kind, key, expected) in spec.baselines) {
                baselineRepo.upsert(groupId, kind, key, expected, "baseline-review", now.minus(9, ChronoUnit.DAYS))
            }
            baselineIds[groupId] = baselineRepo.all(groupId).toMutableList()
        }

        for (host in hostSpecs) {
            val groupId = groups.getValue(host.groupSlug)
            val hostId = hostRepo.create(
                hostname = host.hostname,
                groupId = groupId,
                os = host.os,
                ipAddress = host.ipAddress,
                agentVersion = host.agentVersion,
                status = host.status,
                lastSeenAt = now.minus(host.minutesSinceSeen, ChronoUnit.MINUTES),
                createdAt = now.minus(120, ChronoUnit.DAYS),
            )
            hostRepo.copyBaselineAsRecorded(hostId, groupId, now.minus(host.minutesSinceSeen, ChronoUnit.MINUTES))
            for ((kind, key, value) in host.overrides) {
                if (value == null) {
                    db.read { connection ->
                        connection.update(
                            "DELETE FROM host_values WHERE host_id = ? AND kind = ? AND key_name = ?",
                            hostId, kind.name, key,
                        )
                    }
                } else {
                    db.read { connection ->
                        connection.update(
                            """
                            UPDATE host_values SET actual_value = ?, recorded_at = ?
                            WHERE host_id = ? AND kind = ? AND key_name = ?
                            """.trimIndent(),
                            value, now.minus(host.minutesSinceSeen, ChronoUnit.MINUTES), hostId, kind.name, key,
                        )
                    }
                }
            }
        }
    }

    /**
     * Weekly audits for the previous seven weeks. The findings are generated from a fixed seed so
     * the trend chart is stable between boots while still showing movement.
     */
    private fun seedHistory() {
        val now = Instant.now(clock)
        val groups = hostRepo.groups()
        val hostsByGroup = hostRepo.list().groupBy { it.groupId }
        val baselinesByGroup = baselineRepo.all().groupBy { it.groupId }
        val random = java.util.Random(20240917L)

        for (weeksAgo in 7 downTo 1) {
            val startedAt = now.minus(weeksAgo * 7L, ChronoUnit.DAYS)
                .truncatedTo(ChronoUnit.HOURS)
            val runId = auditRepo.start("cron:scheduled-audit", startedAt)
            val items = mutableListOf<NewDrift>()

            groups.forEachIndexed { groupIndex, group ->
                val groupHosts = hostsByGroup[group.id].orEmpty()
                val groupBaselines = baselinesByGroup[group.id].orEmpty()
                if (groupHosts.isEmpty() || groupBaselines.isEmpty()) return@forEachIndexed

                val findings = 2 + ((weeksAgo * 3 + groupIndex * 4) % 7)
                repeat(findings) { index ->
                    val host = groupHosts[(index + weeksAgo + groupIndex) % groupHosts.size]
                    val baseline = groupBaselines[(index * 2 + weeksAgo) % groupBaselines.size]
                    items += historicalFinding(runId, host, baseline, startedAt, weeksAgo, random)
                }
            }

            db.transaction { connection -> driftRepo.insertBatch(connection, items) }
            val duration = 40L + random.nextInt(70)
            auditRepo.complete(
                runId = runId,
                completedAt = startedAt.plusSeconds(duration),
                hostsChecked = hostsByGroup.values.sumOf { it.size },
                driftCount = items.size,
                note = null,
            )
        }
    }

    private fun historicalFinding(
        runId: Long,
        host: HostRow,
        baseline: Baseline,
        startedAt: Instant,
        weeksAgo: Int,
        random: java.util.Random,
    ): NewDrift {
        val actual: String? = when {
            random.nextInt(10) == 0 -> null
            baseline.kind == ValueKind.PACKAGE -> "9.${4 + random.nextInt(3)}p1-1ubuntu4"
            baseline.expectedValue == "no" -> "yes"
            baseline.expectedValue == "yes" -> "no"
            baseline.expectedValue.toIntOrNull() != null -> (baseline.expectedValue.toInt() / 2).toString()
            else -> "TLSv1.1 TLSv1.2"
        }
        val status = when {
            weeksAgo >= 5 -> DriftStatus.ACCEPTED
            weeksAgo >= 3 -> DriftStatus.ACKNOWLEDGED
            random.nextBoolean() -> DriftStatus.ACKNOWLEDGED
            else -> DriftStatus.OPEN
        }
        return NewDrift(
            runId = runId,
            hostId = host.id,
            groupId = host.groupId,
            kind = baseline.kind,
            key = baseline.key,
            expectedValue = baseline.expectedValue,
            actualValue = actual,
            severity = when {
                actual == null -> Severity.CRITICAL
                baseline.key.startsWith("security.") -> Severity.CRITICAL
                baseline.kind == ValueKind.SETTING -> Severity.HIGH
                else -> Severity.MEDIUM
            },
            status = status,
            createdAt = startedAt,
        )
    }

    /** Plants two operator acknowledgements so the acknowledged view is not empty on first load. */
    private fun acknowledgeTwoFindings() {
        val run = auditRepo.latestCompleted() ?: return
        val at = Instant.now(clock)
        driftRepo.list(runId = run.id).filter { it.status == DriftStatus.OPEN }
            .filter { it.key == "security.ssh.permit_root_login" || it.key == "openssh-server" }
            .take(2)
            .forEach { item ->
                driftRepo.acknowledge(
                    id = item.id,
                    by = "mira.okafor",
                    at = at,
                    note = "Terminator nodes still allow root for the key-rotation window; tracked in OPS-4412.",
                )
            }
    }

    private data class GroupSpec(
        val name: String,
        val slug: String,
        val environment: String,
        val description: String,
        val baselines: List<Triple<ValueKind, String, String>>,
    )

    private data class HostSpec(
        val hostname: String,
        val groupSlug: String,
        val os: String,
        val ipAddress: String,
        val agentVersion: String,
        val status: String,
        val minutesSinceSeen: Long,
        val overrides: List<Triple<ValueKind, String, String?>> = emptyList(),
    )

    private val commonHardening = listOf(
        Triple(ValueKind.SETTING, "security.ssh.permit_root_login", "no"),
        Triple(ValueKind.SETTING, "security.ssh.password_authentication", "no"),
        Triple(ValueKind.SETTING, "security.kernel.randomize_va_space", "2"),
    )

    private val groupSpecs: List<GroupSpec> = listOf(
        GroupSpec(
            name = "Edge Frankfurt",
            slug = "edge-fra",
            environment = "production",
            description = "Anycast TLS terminators behind the FRA point of presence. No shell access, 90-day key rotation.",
            baselines = commonHardening + listOf(
                Triple(ValueKind.PACKAGE, "openssh-server", "9.6p1-3ubuntu13.5"),
                Triple(ValueKind.PACKAGE, "nginx", "1.24.0-2ubuntu7.2"),
                Triple(ValueKind.PACKAGE, "auditd", "1:3.1.2-1build1"),
                Triple(ValueKind.PACKAGE, "certbot", "2.9.0-1"),
                Triple(ValueKind.SETTING, "nginx.tls_protocols", "TLSv1.2 TLSv1.3"),
            ),
        ),
        GroupSpec(
            name = "Core API us-east-1",
            slug = "core-use1",
            environment = "production",
            description = "Customer-facing API fleet, autoscaled between 6 and 24 nodes. Drains before every deploy.",
            baselines = commonHardening + listOf(
                Triple(ValueKind.PACKAGE, "openssh-server", "9.6p1-3ubuntu13.5"),
                Triple(ValueKind.PACKAGE, "postgresql-client", "16.4-1.pgdg22.04+1"),
                Triple(ValueKind.PACKAGE, "python3", "3.12.3-0ubuntu1"),
                Triple(ValueKind.SETTING, "time.chrony.synchronised", "yes"),
                Triple(ValueKind.SETTING, "security.audit.max_log_file_mb", "50"),
            ),
        ),
        GroupSpec(
            name = "Data Pipeline",
            slug = "data-pipeline",
            environment = "production",
            description = "Batch ingestion and scheduler workers on a nightly window, pinned to long-lived instances.",
            baselines = commonHardening + listOf(
                Triple(ValueKind.PACKAGE, "openssh-server", "9.6p1-3ubuntu13.5"),
                Triple(ValueKind.PACKAGE, "python3", "3.12.3-0ubuntu1"),
                Triple(ValueKind.PACKAGE, "auditd", "1:3.1.2-1build1"),
                Triple(ValueKind.PACKAGE, "default-jre", "21.0.4-1"),
                Triple(ValueKind.SETTING, "security.audit.max_log_file_mb", "50"),
                Triple(ValueKind.SETTING, "kernel.vm.swappiness", "10"),
            ),
        ),
        GroupSpec(
            name = "Build Fleet",
            slug = "build-fleet",
            environment = "staging",
            description = "CI runners and container builders. Staged rollouts land here one week before production.",
            baselines = commonHardening + listOf(
                Triple(ValueKind.PACKAGE, "openssh-server", "9.6p1-3ubuntu13.5"),
                Triple(ValueKind.PACKAGE, "docker-ce", "5:27.1.1-1~ubuntu.22.04~jammy"),
                Triple(ValueKind.PACKAGE, "git", "1:2.43.0-1ubuntu7"),
                Triple(ValueKind.SETTING, "nginx.tls_protocols", "TLSv1.2 TLSv1.3"),
                Triple(ValueKind.SETTING, "kernel.vm.swappiness", "10"),
            ),
        ),
    )

    private val hostSpecs: List<HostSpec> = listOf(
        HostSpec("edge-fra-01", "edge-fra", "Ubuntu 24.04 LTS", "10.20.4.11", "1.8.2", "online", 4),
        HostSpec(
            "edge-fra-02", "edge-fra", "Ubuntu 24.04 LTS", "10.20.4.12", "1.8.2", "online", 7,
            overrides = listOf(
                Triple(ValueKind.SETTING, "security.ssh.permit_root_login", "yes"),
                Triple(ValueKind.PACKAGE, "openssh-server", "9.3p1-1ubuntu3.6"),
            ),
        ),
        HostSpec("edge-fra-03", "edge-fra", "Ubuntu 24.04 LTS", "10.20.4.13", "1.8.1", "online", 12),
        HostSpec(
            "edge-fra-04", "edge-fra", "Ubuntu 24.04 LTS", "10.20.4.14", "1.7.9", "stale", 51,
            overrides = listOf(
                Triple(ValueKind.SETTING, "nginx.tls_protocols", null),
            ),
        ),
        HostSpec("core-use1-a1", "core-use1", "Ubuntu 22.04 LTS", "10.24.8.31", "1.8.2", "online", 2),
        HostSpec(
            "core-use1-a2", "core-use1", "Ubuntu 22.04 LTS", "10.24.8.32", "1.8.2", "online", 6,
            overrides = listOf(
                Triple(ValueKind.PACKAGE, "openssh-server", "8.9p1-3ubuntu0.10"),
                Triple(ValueKind.SETTING, "security.kernel.randomize_va_space", "0"),
            ),
        ),
        HostSpec(
            "core-use1-b1", "core-use1", "Ubuntu 24.04 LTS", "10.24.8.41", "1.8.2", "online", 9,
            overrides = listOf(
                Triple(ValueKind.SETTING, "time.chrony.synchronised", "no"),
            ),
        ),
        HostSpec("core-use1-b2", "core-use1", "Ubuntu 24.04 LTS", "10.24.8.42", "1.8.1", "online", 11),
        HostSpec("data-ingest-01", "data-pipeline", "Debian 12", "10.30.8.5", "1.8.2", "online", 3),
        HostSpec(
            "data-ingest-02", "data-pipeline", "Debian 12", "10.30.8.6", "1.8.2", "online", 8,
            overrides = listOf(
                Triple(ValueKind.SETTING, "security.audit.max_log_file_mb", "20"),
            ),
        ),
        HostSpec(
            "data-worker-03", "data-pipeline", "Ubuntu 24.04 LTS", "10.30.9.14", "1.8.1", "online", 14,
            overrides = listOf(
                Triple(ValueKind.SETTING, "security.ssh.permit_root_login", "yes"),
                Triple(ValueKind.PACKAGE, "auditd", null),
            ),
        ),
        HostSpec(
            "ci-runner-01", "build-fleet", "Ubuntu 22.04 LTS", "10.40.1.21", "1.8.2", "online", 5,
            overrides = listOf(
                Triple(ValueKind.PACKAGE, "openssh-server", "9.2p1-2ubuntu1"),
                Triple(ValueKind.SETTING, "nginx.tls_protocols", "TLSv1.1 TLSv1.2"),
            ),
        ),
        HostSpec("ci-runner-02", "build-fleet", "Ubuntu 22.04 LTS", "10.40.1.22", "1.8.2", "online", 10),
        HostSpec(
            "ci-builder-03", "build-fleet", "Ubuntu 22.04 LTS", "10.40.2.9", "1.7.9", "stale", 96,
            overrides = listOf(
                Triple(ValueKind.SETTING, "kernel.vm.swappiness", "60"),
                Triple(ValueKind.PACKAGE, "git", null),
            ),
        ),
    )
}

data class SeedSummary(
    val seeded: Boolean,
    val users: Int,
    val hosts: Int,
    val runs: Int,
    val driftItems: Int,
)
