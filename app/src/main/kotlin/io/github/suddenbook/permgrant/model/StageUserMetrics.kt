package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Captures per-user execution or audit counters for a single stage. */
@Serializable
data class StageUserMetrics(
    val userId: Int,
    val packagesEvaluated: Int = 0,
    val actionableCount: Int = 0,
    val alreadyCleanCount: Int = 0,
    val allowlistedCount: Int = 0,
    val flagsClearedCount: Int = 0,
    val uidConflictsFixedCount: Int = 0,
    val expectedSkippedCount: Int = 0,
    val failedCount: Int = 0,
    val breakdownByKey: Map<String, Int> = emptyMap(),
    val errorSamples: List<String> = emptyList(),
)
