package dev.driftwatch.service

import dev.driftwatch.db.Db
import dev.driftwatch.db.query
import dev.driftwatch.model.GroupTrend
import dev.driftwatch.model.HostGroup
import dev.driftwatch.model.TrendData
import dev.driftwatch.model.TrendRun
import dev.driftwatch.repo.HostRepo

/**
 * Per-group drift counts across recent completed audit runs.
 *
 * Two queries total per render: the run window and one grouped aggregate of OPEN findings per
 * group per run. Rendering never loops a query per host or per group.
 */
class TrendService(
    private val db: Db,
    private val hostRepo: HostRepo,
) {
    private val seriesColors = listOf("#0074ca", "#d55e00", "#009e73", "#cc79a7", "#8c5bd6")

    fun load(runLimit: Int = 8): TrendData {
        val runs = db.read { connection ->
            connection.query(
                """
                SELECT id, started_at FROM audit_runs
                WHERE status = 'COMPLETED'
                ORDER BY started_at DESC, id DESC
                """.trimIndent(),
            ) { row -> TrendRun(row.getLong("id"), row.getTimestamp("started_at").toInstant()) }
                .take(runLimit)
                .reversed()
        }
        if (runs.isEmpty()) return TrendData(emptyList(), emptyList())

        val runIds = runs.map { it.runId }
        val placeholders = runIds.joinToString(",") { "?" }
        val counts: Map<Pair<Long, Long>, Int> = db.read { connection ->
            connection.query(
                """
                SELECT group_id, audit_run_id, COUNT(*) AS n
                FROM drift_items
                WHERE audit_run_id IN ($placeholders) AND status = 'OPEN'
                GROUP BY group_id, audit_run_id
                """.trimIndent(),
                *runIds.toTypedArray(),
            ) { row -> (row.getLong("group_id") to row.getLong("audit_run_id")) to row.getInt("n") }
                .toMap()
        }

        val groups = hostRepo.groups()
        val series = groups.mapIndexed { index, group ->
            GroupTrend(
                groupId = group.id,
                groupName = group.name,
                counts = runs.map { run -> counts[group.id to run.runId] ?: 0 },
                color = seriesColors[index % seriesColors.size],
            )
        }
        return TrendData(runs, series)
    }

    fun groupSeries(group: HostGroup, runLimit: Int = 12): TrendData {
        val all = load(runLimit)
        return all.copy(series = all.series.filter { it.groupId == group.id })
    }
}
