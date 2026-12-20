package dev.driftwatch.repo

import dev.driftwatch.db.Db
import dev.driftwatch.db.query
import dev.driftwatch.db.queryOne
import dev.driftwatch.db.update
import dev.driftwatch.model.Baseline
import dev.driftwatch.model.ValueKind
import java.time.Instant

class BaselineRepo(private val db: Db) {

    fun all(groupId: Long? = null): List<Baseline> = db.read { connection ->
        val sql = buildString {
            append(
                """
                SELECT b.id, b.group_id, g.group_name AS group_name, b.kind, b.key_name,
                       b.expected_value, b.updated_at, b.updated_by
                FROM baselines b
                JOIN host_groups g ON g.id = b.group_id
                """.trimIndent(),
            )
            if (groupId != null) append("\nWHERE b.group_id = ?")
            append("\nORDER BY g.group_name, b.kind, b.key_name")
        }
        val params = if (groupId != null) arrayOf<Any?>(groupId) else emptyArray()
        connection.query(sql, *params) { row ->
            Baseline(
                id = row.getLong("id"),
                groupId = row.getLong("group_id"),
                groupName = row.getString("group_name"),
                kind = parseKind(row.getString("kind")),
                key = row.getString("key_name"),
                expectedValue = row.getString("expected_value"),
                updatedAt = row.getTimestamp("updated_at").toInstant(),
                updatedBy = row.getString("updated_by"),
            )
        }
    }

    fun findFor(groupId: Long, kind: ValueKind, key: String): Baseline? = db.read { connection ->
        connection.queryOne(
            """
            SELECT b.id, b.group_id, g.group_name AS group_name, b.kind, b.key_name,
                   b.expected_value, b.updated_at, b.updated_by
            FROM baselines b JOIN host_groups g ON g.id = b.group_id
            WHERE b.group_id = ? AND b.kind = ? AND b.key_name = ?
            """.trimIndent(),
            groupId, kind.name, key,
        ) { row ->
            Baseline(
                id = row.getLong("id"),
                groupId = row.getLong("group_id"),
                groupName = row.getString("group_name"),
                kind = parseKind(row.getString("kind")),
                key = row.getString("key_name"),
                expectedValue = row.getString("expected_value"),
                updatedAt = row.getTimestamp("updated_at").toInstant(),
                updatedBy = row.getString("updated_by"),
            )
        }
    }

    fun upsert(
        groupId: Long,
        kind: ValueKind,
        key: String,
        expectedValue: String,
        updatedBy: String,
        updatedAt: Instant,
    ): Int = db.read { connection ->
        connection.update(
            """
            MERGE INTO baselines (group_id, kind, key_name, expected_value, updated_at, updated_by)
            KEY (group_id, kind, key_name)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            groupId, kind.name, key, expectedValue, updatedAt, updatedBy,
        )
    }

    fun updateExpected(baselineId: Long, expectedValue: String, updatedBy: String, updatedAt: Instant): Int =
        db.read { connection ->
            connection.update(
                "UPDATE baselines SET expected_value = ?, updated_at = ?, updated_by = ? WHERE id = ?",
                expectedValue, updatedAt, updatedBy, baselineId,
            )
        }

    fun count(): Int = db.read { connection ->
        connection.queryOne("SELECT COUNT(*) FROM baselines") { it.getInt(1) } ?: 0
    }
}
