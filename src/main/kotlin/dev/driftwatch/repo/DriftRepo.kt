package dev.driftwatch.repo

import dev.driftwatch.db.Db
import dev.driftwatch.db.insert
import dev.driftwatch.db.query
import dev.driftwatch.db.queryOne
import dev.driftwatch.db.update
import dev.driftwatch.model.DriftFilter
import dev.driftwatch.model.DriftRow
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.model.Severity
import dev.driftwatch.model.ValueKind
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant

class DriftRepo(private val db: Db) {

    private val selectColumns = """
        SELECT d.id, d.audit_run_id, r.started_at AS run_started_at, d.host_id, h.hostname,
               d.group_id, g.group_name AS group_name, d.kind, d.key_name, d.expected_value,
               d.actual_value, d.severity, d.status, d.created_at, d.resolved_at,
               d.resolved_by, d.note
        FROM drift_items d
        JOIN audit_runs r ON r.id = d.audit_run_id
        JOIN hosts h ON h.id = d.host_id
        JOIN host_groups g ON g.id = d.group_id
    """.trimIndent()

    fun list(filter: DriftFilter = DriftFilter(), runId: Long? = null, limit: Int = 200): List<DriftRow> {
        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        if (runId != null) {
            conditions += "d.audit_run_id = ?"
            params += runId
        }
        if (filter.status != null) {
            conditions += "d.status = ?"
            params += filter.status.name
        }
        if (filter.severity != null) {
            conditions += "d.severity = ?"
            params += filter.severity.name
        }
        if (filter.groupId != null) {
            conditions += "d.group_id = ?"
            params += filter.groupId
        }
        if (!filter.search.isNullOrBlank()) {
            conditions += "(LOWER(h.hostname) LIKE ? OR LOWER(d.key_name) LIKE ?)"
            val pattern = "%" + filter.search.lowercase() + "%"
            params += pattern
            params += pattern
        }
        val where = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")
        val sql = """
            $selectColumns
            $where
            ORDER BY CASE d.status WHEN 'OPEN' THEN 0 WHEN 'ACKNOWLEDGED' THEN 1 ELSE 2 END,
                     CASE d.severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END,
                     h.hostname, d.key_name
        """.trimIndent()

        return db.read { connection ->
            connection.query(sql, *params.toTypedArray()) { row -> mapRow(row) }
        }.take(limit)
    }

    fun byId(id: Long): DriftRow? = db.read { connection ->
        connection.queryOne("$selectColumns\nWHERE d.id = ?", id) { row -> mapRow(row) }
    }

    fun forHost(hostId: Long, limit: Int = 12): List<DriftRow> = db.read { connection ->
        connection.query(
            "$selectColumns\nWHERE d.host_id = ?\nORDER BY r.started_at DESC, d.key_name",
            hostId,
        ) { row -> mapRow(row) }.take(limit)
    }

    fun forRun(runId: Long): List<DriftRow> = db.read { connection ->
        connection.query(
            "$selectColumns\nWHERE d.audit_run_id = ?\nORDER BY d.severity, h.hostname",
            runId,
        ) { row -> mapRow(row) }
    }

    fun countsForRun(runId: Long): Map<DriftStatus, Int> = db.read { connection ->
        connection.query(
            "SELECT status, COUNT(*) AS n FROM drift_items WHERE audit_run_id = ? GROUP BY status",
            runId,
        ) { row -> parseStatus(row.getString("status")) to row.getInt("n") }.toMap()
    }

    fun openBySeverity(runId: Long): List<Pair<Severity, Int>> = db.read { connection ->
        connection.query(
            """
            SELECT severity, COUNT(*) AS n FROM drift_items
            WHERE audit_run_id = ? AND status = 'OPEN'
            GROUP BY severity
            """.trimIndent(),
            runId,
        ) { row -> parseSeverity(row.getString("severity")) to row.getInt("n") }
            .sortedBy { it.first.ordinal }
    }

    fun openCountByGroup(runId: Long): Map<Long, Int> = db.read { connection ->
        connection.query(
            "SELECT group_id, COUNT(*) AS n FROM drift_items WHERE audit_run_id = ? AND status = 'OPEN' GROUP BY group_id",
            runId,
        ) { row -> row.getLong("group_id") to row.getInt("n") }.toMap()
    }

    fun compliantHostCount(runId: Long): Int = db.read { connection ->
        connection.queryOne(
            """
            SELECT COUNT(*) FROM hosts h
            WHERE NOT EXISTS (
                SELECT 1 FROM drift_items d
                WHERE d.audit_run_id = ? AND d.host_id = h.id AND d.status <> 'ACCEPTED'
            )
            """.trimIndent(),
            runId,
        ) { it.getInt(1) } ?: 0
    }

    /** Acknowledgement never touches the baseline; it only records the operator decision. */
    fun acknowledge(id: Long, by: String, at: Instant, note: String?): Boolean = db.read { connection ->
        connection.update(
            """
            UPDATE drift_items
            SET status = 'ACKNOWLEDGED', resolved_at = ?, resolved_by = ?, note = ?
            WHERE id = ? AND status = 'OPEN'
            """.trimIndent(),
            at, by, note, id,
        ) > 0
    }

    fun markAccepted(connection: Connection, id: Long, by: String, at: Instant): Boolean =
        connection.update(
            "UPDATE drift_items SET status = 'ACCEPTED', resolved_at = ?, resolved_by = ? WHERE id = ?",
            at, by, id,
        ) > 0

    /** Carries a prior acknowledgement forward when the same finding reappears unchanged. */
    fun acknowledgedValues(hostIds: List<Long>): Map<String, DriftStatus> {
        if (hostIds.isEmpty()) return emptyMap()
        val placeholders = hostIds.joinToString(",") { "?" }
        return db.read { connection ->
            connection.query(
                """
                SELECT host_id, kind, key_name, actual_value, status
                FROM drift_items
                WHERE audit_run_id = (SELECT MAX(id) FROM audit_runs WHERE status = 'COMPLETED')
                  AND status = 'ACKNOWLEDGED'
                  AND host_id IN ($placeholders)
                """.trimIndent(),
                *hostIds.toTypedArray(),
            ) { row ->
                val key = keyOf(row.getLong("host_id"), row.getString("kind"), row.getString("key_name"))
                key to parseStatus(row.getString("status"))
            }.toMap()
        }
    }

    fun insertBatch(connection: Connection, items: List<NewDrift>): Int {
        if (items.isEmpty()) return 0
        val sql = """
            INSERT INTO drift_items (audit_run_id, host_id, group_id, kind, key_name, expected_value,
                                     actual_value, severity, status, created_at, resolved_at, resolved_by, note)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, NULL)
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            items.forEach { item ->
                statement.setLong(1, item.runId)
                statement.setLong(2, item.hostId)
                statement.setLong(3, item.groupId)
                statement.setString(4, item.kind.name)
                statement.setString(5, item.key)
                statement.setString(6, item.expectedValue)
                if (item.actualValue == null) statement.setNull(7, java.sql.Types.VARCHAR)
                else statement.setString(7, item.actualValue)
                statement.setString(8, item.severity.name)
                statement.setString(9, item.status.name)
                statement.setTimestamp(10, java.sql.Timestamp.from(item.createdAt))
                statement.addBatch()
            }
            return statement.executeBatch().sum()
        }
    }

    fun count(): Int = db.read { connection ->
        connection.queryOne("SELECT COUNT(*) FROM drift_items") { it.getInt(1) } ?: 0
    }

    companion object {
        fun keyOf(hostId: Long, kind: String, key: String): String = "$hostId|$kind|$key"
    }

    private fun mapRow(row: ResultSet) = DriftRow(
        id = row.getLong("id"),
        runId = row.getLong("audit_run_id"),
        runStartedAt = row.getTimestamp("run_started_at").toInstant(),
        hostId = row.getLong("host_id"),
        hostname = row.getString("hostname"),
        groupId = row.getLong("group_id"),
        groupName = row.getString("group_name"),
        kind = parseKind(row.getString("kind")),
        key = row.getString("key_name"),
        expectedValue = row.getString("expected_value"),
        actualValue = row.getString("actual_value"),
        severity = parseSeverity(row.getString("severity")),
        status = parseStatus(row.getString("status")),
        createdAt = row.getTimestamp("created_at").toInstant(),
        resolvedAt = row.getTimestamp("resolved_at")?.toInstant(),
        resolvedBy = row.getString("resolved_by"),
        note = row.getString("note"),
    )

    private fun parseStatus(raw: String?): DriftStatus =
        runCatching { DriftStatus.valueOf(raw ?: "") }.getOrDefault(DriftStatus.OPEN)
}

data class NewDrift(
    val runId: Long,
    val hostId: Long,
    val groupId: Long,
    val kind: ValueKind,
    val key: String,
    val expectedValue: String,
    val actualValue: String?,
    val severity: Severity,
    val status: DriftStatus,
    val createdAt: Instant,
)

fun parseSeverity(raw: String?): Severity =
    runCatching { Severity.valueOf(raw ?: "") }.getOrDefault(Severity.MEDIUM)
