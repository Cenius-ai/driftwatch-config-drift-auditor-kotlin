package dev.driftwatch.repo

import dev.driftwatch.db.Db
import dev.driftwatch.db.insert
import dev.driftwatch.db.instantOrNull
import dev.driftwatch.db.query
import dev.driftwatch.db.queryOne
import dev.driftwatch.db.update
import dev.driftwatch.model.HostGroup
import dev.driftwatch.model.HostRow
import dev.driftwatch.model.HostValue
import dev.driftwatch.model.ValueKind
import java.time.Instant

class HostRepo(private val db: Db) {

    fun groups(): List<HostGroup> = db.read { connection ->
        connection.query(
            """
            SELECT g.id, g.group_name AS name, g.slug, g.environment, g.description,
                   (SELECT COUNT(*) FROM hosts h WHERE h.group_id = g.id) AS host_count,
                   (SELECT COUNT(*) FROM drift_items d
                     WHERE d.group_id = g.id AND d.status = 'OPEN'
                       AND d.audit_run_id = (SELECT MAX(id) FROM audit_runs WHERE status = 'COMPLETED')) AS open_drift
            FROM host_groups g
            ORDER BY g.group_name
            """.trimIndent(),
        ) { row ->
            HostGroup(
                id = row.getLong("id"),
                name = row.getString("name"),
                slug = row.getString("slug"),
                environment = row.getString("environment"),
                description = row.getString("description"),
                hostCount = row.getInt("host_count"),
                openDrift = row.getInt("open_drift"),
            )
        }
    }

    fun groupById(id: Long): HostGroup? = db.read { connection ->
        connection.queryOne(
            """
            SELECT g.id, g.group_name AS name, g.slug, g.environment, g.description,
                   (SELECT COUNT(*) FROM hosts h WHERE h.group_id = g.id) AS host_count,
                   (SELECT COUNT(*) FROM drift_items d
                     WHERE d.group_id = g.id AND d.status = 'OPEN'
                       AND d.audit_run_id = (SELECT MAX(id) FROM audit_runs WHERE status = 'COMPLETED')) AS open_drift
            FROM host_groups g WHERE g.id = ?
            """.trimIndent(),
            id,
        ) { row ->
            HostGroup(
                id = row.getLong("id"),
                name = row.getString("name"),
                slug = row.getString("slug"),
                environment = row.getString("environment"),
                description = row.getString("description"),
                hostCount = row.getInt("host_count"),
                openDrift = row.getInt("open_drift"),
            )
        }
    }

    fun list(groupId: Long? = null, search: String? = null): List<HostRow> {
        val conditions = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        if (groupId != null) {
            conditions += "h.group_id = ?"
            params += groupId
        }
        if (!search.isNullOrBlank()) {
            conditions += "(LOWER(h.hostname) LIKE ? OR LOWER(h.os) LIKE ?)"
            val pattern = "%" + search.lowercase() + "%"
            params += pattern
            params += pattern
        }
        val where = if (conditions.isEmpty()) "" else "WHERE " + conditions.joinToString(" AND ")

        return db.read { connection ->
            connection.query(
                """
                SELECT h.id, h.hostname, h.group_id, g.group_name AS group_name, h.os, h.ip_address,
                       h.agent_version, h.status, h.last_seen_at,
                       COALESCE(d.drift_count, 0) AS drift_count
                FROM hosts h
                JOIN host_groups g ON g.id = h.group_id
                LEFT JOIN (
                    SELECT host_id, COUNT(*) AS drift_count
                    FROM drift_items
                    WHERE audit_run_id = (SELECT MAX(id) FROM audit_runs WHERE status = 'COMPLETED')
                      AND status <> 'ACCEPTED'
                    GROUP BY host_id
                ) d ON d.host_id = h.id
                $where
                ORDER BY drift_count DESC, h.hostname
                """.trimIndent(),
                *params.toTypedArray(),
            ) { row ->
                HostRow(
                    id = row.getLong("id"),
                    hostname = row.getString("hostname"),
                    groupId = row.getLong("group_id"),
                    groupName = row.getString("group_name"),
                    os = row.getString("os"),
                    ipAddress = row.getString("ip_address"),
                    agentVersion = row.getString("agent_version"),
                    status = row.getString("status"),
                    lastSeenAt = row.getTimestamp("last_seen_at").toInstant(),
                    driftCount = row.getInt("drift_count"),
                )
            }
        }
    }

    fun byId(id: Long): HostRow? = db.read { connection ->
        connection.queryOne(
            """
            SELECT h.id, h.hostname, h.group_id, g.group_name AS group_name, h.os, h.ip_address,
                   h.agent_version, h.status, h.last_seen_at,
                   (SELECT COUNT(*) FROM drift_items d
                     WHERE d.host_id = h.id AND d.status <> 'ACCEPTED'
                       AND d.audit_run_id = (SELECT MAX(id) FROM audit_runs WHERE status = 'COMPLETED')) AS drift_count
            FROM hosts h
            JOIN host_groups g ON g.id = h.group_id
            WHERE h.id = ?
            """.trimIndent(),
            id,
        ) { row ->
            HostRow(
                id = row.getLong("id"),
                hostname = row.getString("hostname"),
                groupId = row.getLong("group_id"),
                groupName = row.getString("group_name"),
                os = row.getString("os"),
                ipAddress = row.getString("ip_address"),
                agentVersion = row.getString("agent_version"),
                status = row.getString("status"),
                lastSeenAt = row.getTimestamp("last_seen_at").toInstant(),
                driftCount = row.getInt("drift_count"),
            )
        }
    }

    fun valuesForHost(hostId: Long): List<HostValue> = db.read { connection ->
        connection.query(
            "SELECT kind, key_name, actual_value, recorded_at FROM host_values WHERE host_id = ? ORDER BY kind, key_name",
            hostId,
        ) { row ->
            HostValue(
                kind = parseKind(row.getString("kind")),
                key = row.getString("key_name"),
                value = row.getString("actual_value"),
                recordedAt = row.getTimestamp("recorded_at").toInstant(),
            )
        }
    }

    fun create(
        hostname: String,
        groupId: Long,
        os: String,
        ipAddress: String,
        agentVersion: String,
        status: String,
        lastSeenAt: Instant,
        createdAt: Instant,
    ): Long = db.read { connection ->
        connection.insert(
            """
            INSERT INTO hosts (hostname, group_id, os, ip_address, agent_version, status, last_seen_at, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            hostname, groupId, os, ipAddress, agentVersion, status, lastSeenAt, createdAt,
        )
    }

    /**
     * A newly enrolled host reports the group baseline until its agent checks in, so it shows up
     * in the inventory as compliant rather than as an instant pile of missing-value drift.
     */
    fun copyBaselineAsRecorded(hostId: Long, groupId: Long, recordedAt: Instant): Int = db.read { connection ->
        connection.update(
            """
            INSERT INTO host_values (host_id, kind, key_name, actual_value, recorded_at)
            SELECT ?, kind, key_name, expected_value, ?
            FROM baselines WHERE group_id = ?
            """.trimIndent(),
            hostId, recordedAt, groupId,
        )
    }

    fun existsByHostname(hostname: String): Boolean = db.read { connection ->
        connection.queryOne("SELECT 1 FROM hosts WHERE LOWER(hostname) = ?", hostname.lowercase()) { true } == true
    }

    fun count(): Int = db.read { connection ->
        connection.queryOne("SELECT COUNT(*) FROM hosts") { it.getInt(1) } ?: 0
    }

    private fun parseKind(raw: String?): ValueKind =
        runCatching { ValueKind.valueOf(raw ?: "") }.getOrDefault(ValueKind.SETTING)
}

/** Shared row helper used by the drift queries that join runs, hosts and groups. */
internal fun parseKind(raw: String?): ValueKind =
    runCatching { ValueKind.valueOf(raw ?: "") }.getOrDefault(ValueKind.SETTING)
