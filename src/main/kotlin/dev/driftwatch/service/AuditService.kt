package dev.driftwatch.service

import dev.driftwatch.db.Db
import dev.driftwatch.db.insert
import dev.driftwatch.db.query
import dev.driftwatch.db.update
import dev.driftwatch.model.Baseline
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.model.ValueKind
import dev.driftwatch.repo.DriftRepo
import dev.driftwatch.repo.NewDrift
import java.time.Clock
import java.time.Instant
import org.slf4j.LoggerFactory

/**
 * The drift evaluation engine.
 *
 * For every host it compares the recorded values against its host group's declared baseline:
 * a missing key or a different value is a drift item. Acknowledged findings survive a re-audit
 * when the recorded value has not changed, so operator decisions are not lost on the next run.
 *
 * Every query here is grouped or joined in SQL — the engine never loops a query per host.
 */
class AuditService(
    private val db: Db,
    private val clock: Clock,
    private val driftRepo: DriftRepo,
) {
    private val log = LoggerFactory.getLogger(AuditService::class.java)

    fun runAudit(triggeredBy: String): AuditResult {
        val startedAt = Instant.now(clock)
        val runId = db.transaction { connection ->
            connection.insert(
                """
                INSERT INTO audit_runs (started_at, completed_at, triggered_by, status, hosts_checked, drift_count, note)
                VALUES (?, NULL, ?, 'RUNNING', 0, 0, NULL)
                """.trimIndent(),
                startedAt, triggeredBy,
            )
        }

        val hosts = db.read { connection ->
            connection.query("SELECT id, group_id FROM hosts ORDER BY id") { row ->
                row.getLong("id") to row.getLong("group_id")
            }
        }
        if (hosts.isEmpty()) {
            finishRun(runId, startedAt, hostsChecked = 0, driftCount = 0, note = "no hosts enrolled")
            return AuditResult(runId, 0, 0)
        }

        val baselinesByGroup = loadBaselinesByGroup()
        val valuesByHost = loadValuesByHost()
        val previousAcks = loadPreviousAcknowledgements()

        val pending = mutableListOf<NewDrift>()
        var hostsEvaluated = 0

        hostLoop@ for ((hostId, groupId) in hosts) {
            val recorded = valuesByHost[hostId]
            if (recorded.isNullOrEmpty()) {
                // A host that never reported anything cannot be evaluated; skip it instead of
                // spraying phantom "missing value" rows for every baseline key.
                log.warn("skipping host {} in audit {}: no recorded values", hostId, runId)
                continue@hostLoop
            }
            hostsEvaluated++
            for (baseline in baselinesByGroup[groupId].orEmpty()) {
                val composite = "${baseline.kind.name}|${baseline.key}"
                val actual = recorded[composite]
                if (actual != null && actual == baseline.expectedValue) continue

                val ackKey = DriftRepo.keyOf(hostId, baseline.kind.name, baseline.key)
                val carriedAck = previousAcks.containsKey(ackKey) && previousAcks[ackKey] == actual
                pending += NewDrift(
                    runId = runId,
                    hostId = hostId,
                    groupId = groupId,
                    kind = baseline.kind,
                    key = baseline.key,
                    expectedValue = baseline.expectedValue,
                    actualValue = actual,
                    severity = severityOf(baseline.kind, baseline.key, actual),
                    status = if (carriedAck) DriftStatus.ACKNOWLEDGED else DriftStatus.OPEN,
                    createdAt = startedAt,
                )
            }
        }

        db.transaction { connection ->
            driftRepo.insertBatch(connection, pending)
            connection.update(
                """
                UPDATE audit_runs SET completed_at = ?, status = 'COMPLETED', hosts_checked = ?,
                       drift_count = ?, note = ? WHERE id = ?
                """.trimIndent(),
                Instant.now(clock), hostsEvaluated, pending.size,
                if (pending.isEmpty()) "clean run - every host matched the baseline" else null,
                runId,
            )
        }
        log.info("audit run {} completed: {} hosts evaluated, {} drift items", runId, hostsEvaluated, pending.size)
        return AuditResult(runId, hostsEvaluated, pending.size)
    }

    private fun finishRun(runId: Long, startedAt: Instant, hostsChecked: Int, driftCount: Int, note: String?) {
        db.transaction { connection ->
            connection.update(
                """
                UPDATE audit_runs SET completed_at = ?, status = 'COMPLETED', hosts_checked = ?,
                       drift_count = ?, note = ? WHERE id = ?
                """.trimIndent(),
                Instant.now(clock), hostsChecked, driftCount, note, runId,
            )
        }
        log.info("audit run {} closed without evaluation: {}", runId, note)
    }

    private fun loadBaselinesByGroup(): Map<Long, List<Baseline>> = db.read { connection ->
        connection.query(
            """
            SELECT b.id, b.group_id, g.group_name AS group_name, b.kind, b.key_name,
                   b.expected_value, b.updated_at, b.updated_by
            FROM baselines b JOIN host_groups g ON g.id = b.group_id
            """.trimIndent(),
        ) { row ->
            Baseline(
                id = row.getLong("id"),
                groupId = row.getLong("group_id"),
                groupName = row.getString("group_name"),
                kind = runCatching { ValueKind.valueOf(row.getString("kind")) }.getOrDefault(ValueKind.SETTING),
                key = row.getString("key_name"),
                expectedValue = row.getString("expected_value"),
                updatedAt = row.getTimestamp("updated_at").toInstant(),
                updatedBy = row.getString("updated_by"),
            )
        }.groupBy { it.groupId }
    }

    private fun loadValuesByHost(): Map<Long, Map<String, String?>> = db.read { connection ->
        connection.query("SELECT host_id, kind, key_name, actual_value FROM host_values") { row ->
            val hostId = row.getLong("host_id")
            val composite = "${row.getString("kind")}|${row.getString("key_name")}"
            hostId to (composite to row.getString("actual_value"))
        }
    }.groupBy({ it.first }, { it.second }).mapValues { entry -> entry.value.toMap() }

    private fun loadPreviousAcknowledgements(): Map<String, String?> = db.read { connection ->
        connection.query(
            """
            SELECT host_id, kind, key_name, actual_value FROM drift_items
            WHERE audit_run_id = (SELECT MAX(id) FROM audit_runs WHERE status = 'COMPLETED')
              AND status = 'ACKNOWLEDGED'
            """.trimIndent(),
        ) { row ->
            DriftRepo.keyOf(row.getLong("host_id"), row.getString("kind"), row.getString("key_name")) to
                row.getString("actual_value")
        }.toMap()
    }

    private fun severityOf(kind: ValueKind, key: String, actual: String?): Severity = when {
        actual == null -> Severity.CRITICAL
        key.startsWith("security.") -> Severity.CRITICAL
        kind == ValueKind.SETTING -> Severity.HIGH
        else -> Severity.MEDIUM
    }
}

data class AuditResult(val runId: Long, val hostsChecked: Int, val driftCount: Int)
