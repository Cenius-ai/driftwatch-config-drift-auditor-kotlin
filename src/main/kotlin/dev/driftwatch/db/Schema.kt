package dev.driftwatch.db

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.javatime.timestamp
import org.jetbrains.exposed.sql.transactions.transaction

/**
 * Declared schema.
 *
 * The tables are declared once, with Exposed, and created/migrated idempotently at boot by
 * [SchemaUtils.createMissingTablesAndColumns] — a re-run adds only what is missing (new tables, new
 * columns, new indexes) and never destroys data. Repositories then query these tables with
 * bound-parameter JDBC, so this declaration stays the single source of truth for the shape.
 */
object Users : Table("users") {
    val id = long("id").autoIncrement()
    val email = varchar("email", 190).uniqueIndex()
    val username = varchar("username", 64).uniqueIndex()
    val displayName = varchar("display_name", 120)
    val passwordHash = varchar("password_hash", 120)
    // "role" is a reserved word in H2 2.x; the column is named operator_role to stay unquoted.
    val role = varchar("operator_role", 32)
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(id)
}

object HostGroups : Table("host_groups") {
    val id = long("id").autoIncrement()
    // "name" is reserved in H2 2.x; the column is group_name so it stays unquoted in raw SQL.
    val name = varchar("group_name", 80).uniqueIndex()
    val slug = varchar("slug", 80).uniqueIndex()
    val environment = varchar("environment", 32)
    val description = varchar("description", 400)
    override val primaryKey = PrimaryKey(id)
}

object Hosts : Table("hosts") {
    val id = long("id").autoIncrement()
    val hostname = varchar("hostname", 120).uniqueIndex()
    val groupId = long("group_id").references(HostGroups.id).index()
    val os = varchar("os", 80)
    val ipAddress = varchar("ip_address", 45)
    val agentVersion = varchar("agent_version", 32)
    val status = varchar("status", 16)
    val lastSeenAt = timestamp("last_seen_at")
    val createdAt = timestamp("created_at")
    override val primaryKey = PrimaryKey(id)
}

object Baselines : Table("baselines") {
    val id = long("id").autoIncrement()
    val groupId = long("group_id").references(HostGroups.id).index()
    val kind = varchar("kind", 16)
    val keyName = varchar("key_name", 120)
    val expectedValue = varchar("expected_value", 400)
    val updatedAt = timestamp("updated_at")
    val updatedBy = varchar("updated_by", 120)
    override val primaryKey = PrimaryKey(id)
    init {
        uniqueIndex(groupId, kind, keyName)
    }
}

object HostValues : Table("host_values") {
    val id = long("id").autoIncrement()
    val hostId = long("host_id").references(Hosts.id).index()
    val kind = varchar("kind", 16)
    val keyName = varchar("key_name", 120)
    val actualValue = varchar("actual_value", 400).nullable()
    val recordedAt = timestamp("recorded_at")
    override val primaryKey = PrimaryKey(id)
    init {
        uniqueIndex(hostId, kind, keyName)
    }
}

object AuditRuns : Table("audit_runs") {
    val id = long("id").autoIncrement()
    val startedAt = timestamp("started_at")
    val completedAt = timestamp("completed_at").nullable()
    val triggeredBy = varchar("triggered_by", 120)
    val status = varchar("status", 16)
    val hostsChecked = integer("hosts_checked")
    val driftCount = integer("drift_count")
    val note = varchar("note", 400).nullable()
    override val primaryKey = PrimaryKey(id)
}

object DriftItems : Table("drift_items") {
    val id = long("id").autoIncrement()
    val auditRunId = long("audit_run_id").references(AuditRuns.id).index()
    val hostId = long("host_id").references(Hosts.id).index()
    val groupId = long("group_id").references(HostGroups.id).index()
    val kind = varchar("kind", 16)
    val keyName = varchar("key_name", 120)
    val expectedValue = varchar("expected_value", 400)
    val actualValue = varchar("actual_value", 400).nullable()
    val severity = varchar("severity", 16)
    val status = varchar("status", 24).index()
    val createdAt = timestamp("created_at")
    val resolvedAt = timestamp("resolved_at").nullable()
    val resolvedBy = varchar("resolved_by", 120).nullable()
    val note = varchar("note", 400).nullable()
    override val primaryKey = PrimaryKey(id)
}

object Schema {

    private val tables = arrayOf(Users, HostGroups, Hosts, Baselines, HostValues, AuditRuns, DriftItems)

    /**
     * Creates whatever is missing and nothing more: safe on a fresh clone, safe on every restart,
     * and safe when a table gained a column since the last boot.
     */
    fun create(db: Db) {
        Database.connect(db.dataSource)
        transaction {
            SchemaUtils.createMissingTablesAndColumns(*tables)
        }
    }
}
