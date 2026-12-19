package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Aggregates per-user metrics and timing for one stage of a batch audit or grant run.
 *
 * @property stageId Identifier of the stage that ran (shape: scalar StageId, units: enum identifier).
 * @property dryRun True when executed in read-only audit mode (shape: scalar Boolean, units: flag).
 * @property elapsedMs Wall-clock execution duration of this stage (shape: scalar Long, units: milliseconds).
 * @property perUserMetrics Per-user counters ordered by userId (shape: [U] StageUserMetrics, units: per-user metric records).
 */
@Serializable
data class StageExecutionResult(
    val stageId: StageId,
    val dryRun: Boolean,
    val elapsedMs: Long,
    val perUserMetrics: List<StageUserMetrics>,
) {
    /**
     * Sums actionable items (pending in audit mode, or applied in grant mode) across all users.
     *
     * @return Total actionable count across users (shape: scalar Int, units: operations).
     */
    fun totalActionable(): Int = perUserMetrics.sumOf { it.actionableCount }

    /**
     * Sums already-clean items across all users.
     *
     * @return Total already-clean count across users (shape: scalar Int, units: operations).
     */
    fun totalAlreadyClean(): Int = perUserMetrics.sumOf { it.alreadyCleanCount }

    /**
     * Sums failed items across all users.
     *
     * @return Total failure count across users (shape: scalar Int, units: operations).
     */
    fun totalFailed(): Int = perUserMetrics.sumOf { it.failedCount }
}
