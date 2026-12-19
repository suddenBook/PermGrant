package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Aggregates per-user metrics and timing for one stage of a batch audit or grant run. */
@Serializable
data class StageExecutionResult(
    val stageId: StageId,
    val dryRun: Boolean,
    val elapsedMs: Long,
    val perUserMetrics: List<StageUserMetrics>,
) {
    /** Sums actionable items (pending in audit mode, or applied in grant mode) across all users. */
    fun totalActionable(): Int = perUserMetrics.sumOf { it.actionableCount }

    /** Sums already-clean items across all users. */
    fun totalAlreadyClean(): Int = perUserMetrics.sumOf { it.alreadyCleanCount }

    /** Sums failed items across all users. */
    fun totalFailed(): Int = perUserMetrics.sumOf { it.failedCount }
}
