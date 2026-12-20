package dev.driftwatch.model

import java.time.Instant

/** Roles are intentionally a single authenticated operator role; no finer RBAC is in scope. */
const val ROLE_OPERATOR = "OPERATOR"

enum class ValueKind { PACKAGE, SETTING }

enum class DriftStatus { OPEN, ACKNOWLEDGED, ACCEPTED }

enum class Severity { CRITICAL, HIGH, MEDIUM, LOW }

enum class RunStatus { RUNNING, COMPLETED }

data class User(
    val id: Long,
    val email: String,
    val username: String,
    val displayName: String,
    val role: String,
)

data class HostGroup(
    val id: Long,
    val name: String,
    val slug: String,
    val environment: String,
    val description: String,
    val hostCount: Int = 0,
    val openDrift: Int = 0,
)

data class HostRow(
    val id: Long,
    val hostname: String,
    val groupId: Long,
    val groupName: String,
    val os: String,
    val ipAddress: String,
    val agentVersion: String,
    val status: String,
    val lastSeenAt: Instant,
    val driftCount: Int = 0,
)

data class HostValue(
    val kind: ValueKind,
    val key: String,
    val value: String?,
    val recordedAt: Instant,
)

data class Baseline(
    val id: Long,
    val groupId: Long,
    val groupName: String,
    val kind: ValueKind,
    val key: String,
    val expectedValue: String,
    val updatedAt: Instant,
    val updatedBy: String,
)

data class DriftRow(
    val id: Long,
    val runId: Long,
    val runStartedAt: Instant,
    val hostId: Long,
    val hostname: String,
    val groupId: Long,
    val groupName: String,
    val kind: ValueKind,
    val key: String,
    val expectedValue: String,
    val actualValue: String?,
    val severity: Severity,
    val status: DriftStatus,
    val createdAt: Instant,
    val resolvedAt: Instant?,
    val resolvedBy: String?,
    val note: String?,
)

data class AuditRun(
    val id: Long,
    val startedAt: Instant,
    val completedAt: Instant?,
    val triggeredBy: String,
    val status: RunStatus,
    val hostsChecked: Int,
    val driftCount: Int,
    val note: String? = null,
)

data class DriftFilter(
    val status: DriftStatus? = null,
    val groupId: Long? = null,
    val severity: Severity? = null,
    val search: String? = null,
) {
    fun describe(): String = buildList {
        status?.let { add("status ${it.name.lowercase()}") }
        severity?.let { add("severity ${it.name.lowercase()}") }
        groupId?.let { add("host group selected") }
        search?.takeIf { it.isNotBlank() }?.let { add("search \"$it\"") }
    }.joinToString(", ")
}

data class TrendRun(val runId: Long, val startedAt: Instant)

data class GroupTrend(
    val groupId: Long,
    val groupName: String,
    val counts: List<Int>,
    val color: String,
)

data class TrendData(
    val runs: List<TrendRun>,
    val series: List<GroupTrend>,
) {
    val maxCount: Int get() = series.maxOfOrNull { it.counts.maxOrNull() ?: 0 }?.coerceAtLeast(1) ?: 1
}

data class DashboardStats(
    val totalHosts: Int,
    val compliantHosts: Int,
    val openDrift: Int,
    val acknowledgedDrift: Int,
    val criticalDrift: Int,
    val lastRun: AuditRun?,
    val driftByGroup: List<Pair<HostGroup, Int>>,
    val openBySeverity: List<Pair<Severity, Int>>,
)
