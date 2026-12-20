package dev.driftwatch

import dev.driftwatch.model.DriftFilter
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.ValueKind
import dev.driftwatch.service.OperatorActions
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Engine-level behaviour that the HTTP suite cannot isolate cleanly. */
class AuditEngineTest {

    @Test
    fun `audit skips hosts without recorded values instead of failing`() {
        val services = testServices()
        val group = services.hosts.groups().first()
        val silentHost = services.hosts.create(
            hostname = "silent-node-01",
            groupId = group.id,
            os = "Debian 12",
            ipAddress = "10.99.0.1",
            agentVersion = "1.8.2",
            status = "online",
            lastSeenAt = Instant.now(),
            createdAt = Instant.now(),
        )

        val result = services.auditService.runAudit("test")
        val run = services.audits.byId(result.runId)
        assertNotNull(run)
        assertTrue(run.hostsChecked > 0)
        assertEquals(
            0,
            services.drift.forRun(result.runId).count { it.hostId == silentHost },
            "a host that never reported anything must not produce phantom findings",
        )
    }

    @Test
    fun `acknowledged findings carry forward while the recorded value is unchanged`() {
        val services = testServices()
        val latestRun = services.audits.latestCompleted()
        val item = services.drift.list(DriftFilter(status = DriftStatus.OPEN), runId = latestRun?.id)
            .first { it.actualValue != null }
        val outcome = services.operatorActions.acknowledge(item.id, "tester", "accepted for now")
        assertEquals(OperatorActions.AckResult.Acknowledged, outcome)

        val result = services.auditService.runAudit("test")
        val carried = services.drift.forRun(result.runId)
            .first { it.hostId == item.hostId && it.key == item.key && it.kind == item.kind }
        assertEquals(DriftStatus.ACKNOWLEDGED, carried.status, "the decision should survive the re-audit")
    }

    @Test
    fun `a missing value cannot be accepted as the baseline`() {
        val services = testServices()
        val latest = services.audits.latestCompleted()
        val missing = services.drift.list(runId = latest?.id)
            .first { it.actualValue == null && it.status == DriftStatus.OPEN }
        val baselineBefore = services.baselines.findFor(missing.groupId, missing.kind, missing.key)
        assertNotNull(baselineBefore)

        val outcome = services.operatorActions.acceptAsBaseline(missing.id, "tester")
        assertEquals(OperatorActions.AcceptResult.MissingValue, outcome)
        assertEquals(DriftStatus.OPEN, services.drift.byId(missing.id)?.status)
        assertEquals(
            baselineBefore.expectedValue,
            services.baselines.findFor(missing.groupId, missing.kind, missing.key)?.expectedValue,
        )
    }

    @Test
    fun `seeding twice does not duplicate the estate`() {
        val config = testConfig()
        val services = buildServices(config)
        val hostsBefore = services.hosts.count()
        val runsBefore = services.audits.count()
        val itemsBefore = services.drift.count()

        val summary = services.seed.ensureSeeded()
        assertTrue(!summary.seeded, "the second pass must not seed again")
        assertEquals(hostsBefore, services.hosts.count())
        assertEquals(runsBefore, services.audits.count())
        assertEquals(itemsBefore, services.drift.count())
    }

    @Test
    fun `baseline upsert replaces the expected value without duplicating the key`() {
        val services = testServices()
        val group = services.hosts.groups().first()
        val key = "security.ssh.max_auth_tries"
        services.baselines.upsert(group.id, ValueKind.SETTING, key, "4", "tester", Instant.now())
        services.baselines.upsert(group.id, ValueKind.SETTING, key, "3", "tester", Instant.now())

        val matching = services.baselines.all(group.id).filter { it.key == key }
        assertEquals(1, matching.size)
        assertEquals("3", matching.first().expectedValue)
    }
}
