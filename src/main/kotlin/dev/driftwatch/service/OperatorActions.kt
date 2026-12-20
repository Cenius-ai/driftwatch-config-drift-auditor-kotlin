package dev.driftwatch.service

import dev.driftwatch.db.Db
import dev.driftwatch.db.update
import dev.driftwatch.model.DriftStatus
import dev.driftwatch.repo.BaselineRepo
import dev.driftwatch.repo.DriftRepo
import java.time.Clock
import java.time.Instant

/**
 * Operator decisions on drift items.
 *
 * The two actions are deliberately asymmetric:
 *  - acknowledging records the decision and leaves the declared baseline untouched;
 *  - accepting rewrites the group baseline and leaves every historical drift row untouched.
 */
class OperatorActions(
    private val db: Db,
    private val drift: DriftRepo,
    private val baselines: BaselineRepo,
    private val clock: Clock,
) {
    sealed interface AckResult {
        data object Acknowledged : AckResult
        data object AlreadyResolved : AckResult
        data object NotFound : AckResult
    }

    sealed interface AcceptResult {
        data object Accepted : AcceptResult
        data object AlreadyResolved : AcceptResult
        data object NotFound : AcceptResult
        data object MissingValue : AcceptResult
    }

    fun acknowledge(driftId: Long, by: String, note: String?): AckResult {
        val item = drift.byId(driftId) ?: return AckResult.NotFound
        if (item.status != DriftStatus.OPEN) return AckResult.AlreadyResolved
        val changed = drift.acknowledge(driftId, by, Instant.now(clock), note)
        return if (changed) AckResult.Acknowledged else AckResult.AlreadyResolved
    }

    fun acceptAsBaseline(driftId: Long, by: String): AcceptResult {
        val item = drift.byId(driftId) ?: return AcceptResult.NotFound
        if (item.status != DriftStatus.OPEN) return AcceptResult.AlreadyResolved
        val recorded = item.actualValue ?: return AcceptResult.MissingValue
        val baseline = baselines.findFor(item.groupId, item.kind, item.key) ?: return AcceptResult.NotFound
        val now = Instant.now(clock)
        db.transaction { connection ->
            connection.update(
                "UPDATE baselines SET expected_value = ?, updated_at = ?, updated_by = ? WHERE id = ?",
                recorded, now, by, baseline.id,
            )
            drift.markAccepted(connection, driftId, by, now)
        }
        return AcceptResult.Accepted
    }
}
