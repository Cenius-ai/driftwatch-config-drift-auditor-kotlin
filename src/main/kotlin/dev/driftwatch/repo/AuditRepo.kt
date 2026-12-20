package dev.driftwatch.repo

import dev.driftwatch.db.Db
import dev.driftwatch.db.insert
import dev.driftwatch.db.query
import dev.driftwatch.db.queryOne
import dev.driftwatch.db.update
import dev.driftwatch.model.AuditRun
import dev.driftwatch.model.RunStatus
import java.time.Instant

class AuditRepo(private val db: Db) {

    private val selectColumns = """
        SELECT id, started_at, completed_at, triggered_by, status, hosts_checked, drift_count, note
        FROM audit_runs
    """.trimIndent()

    fun start(triggeredBy: String, startedAt: Instant): Long = db.read { connection ->
        connection.insert(
            """
            INSERT INTO audit_runs (started_at, completed_at, triggered_by, status, hosts_checked, drift_count, note)
            VALUES (?, NULL, ?, 'RUNNING', 0, 0, NULL)
            """.trimIndent(),
            startedAt, triggeredBy,
        )
    }

    fun complete(runId: Long, completedAt: Instant, hostsChecked: Int, driftCount: Int, note: String?): Int =
        db.read { connection ->
            connection.update(
                """
                UPDATE audit_runs
                SET completed_at = ?, status = 'COMPLETED', hosts_checked = ?, drift_count = ?, note = ?
                WHERE id = ?
                """.trimIndent(),
                completedAt, hostsChecked, driftCount, note, runId,
            )
        }

    fun list(limit: Int = 40): List<AuditRun> = db.read { connection ->
        connection.query("$selectColumns\nORDER BY started_at DESC") { row -> mapRow(row) }.take(limit)
    }

    fun byId(id: Long): AuditRun? = db.read { connection ->
        connection.queryOne("$selectColumns\nWHERE id = ?", id) { row -> mapRow(row) }
    }

    fun latestCompleted(): AuditRun? = db.read { connection ->
        connection.queryOne(
            "$selectColumns\nWHERE status = 'COMPLETED' ORDER BY started_at DESC, id DESC LIMIT 1",
        ) { row -> mapRow(row) }
    }

    fun completedRuns(limit: Int = 8): List<AuditRun> = db.read { connection ->
        connection.query(
            "$selectColumns\nWHERE status = 'COMPLETED' ORDER BY started_at DESC, id DESC",
        ) { row -> mapRow(row) }.take(limit)
    }

    fun count(): Int = db.read { connection ->
        connection.queryOne("SELECT COUNT(*) FROM audit_runs") { it.getInt(1) } ?: 0
    }

    private fun mapRow(row: java.sql.ResultSet) = AuditRun(
        id = row.getLong("id"),
        startedAt = row.getTimestamp("started_at").toInstant(),
        completedAt = row.getTimestamp("completed_at")?.toInstant(),
        triggeredBy = row.getString("triggered_by"),
        status = runCatching { RunStatus.valueOf(row.getString("status")) }.getOrDefault(RunStatus.COMPLETED),
        hostsChecked = row.getInt("hosts_checked"),
        driftCount = row.getInt("drift_count"),
        note = row.getString("note"),
    )
}
