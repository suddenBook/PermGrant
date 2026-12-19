package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Captures per-user execution or audit counters for a single stage.
 *
 * @property userId Android user profile ID measured (shape: scalar Int, units: Android user ID).
 * @property packagesEvaluated Count of scoped packages inspected for this user (shape: scalar Int, units: packages).
 * @property actionableCount Items granted (or needing grant in dry-run audit) (shape: scalar Int, units: operations).
 * @property alreadyCleanCount Items already in the desired permitted state (shape: scalar Int, units: operations).
 * @property allowlistedCount Restricted permissions allowlisted prior to granting (shape: scalar Int, units: permissions).
 * @property flagsClearedCount Blocking or transient permission flags cleared (shape: scalar Int, units: permissions).
 * @property uidConflictsFixedCount Blocking UID-level AppOps modes resolved on dedicated UIDs (shape: scalar Int, units: operations).
 * @property expectedSkippedCount Legitimately skipped items such as core UIDs or non-declaring SDK 33+ notification packages (shape: scalar Int, units: items).
 * @property failedCount Operations that failed after fallback handling (shape: scalar Int, units: operations).
 * @property breakdownByKey Optional itemized counters keyed by op name or category (shape: map of String -> Int, units: label to count).
 * @property errorSamples Bounded sample of failure messages for diagnostics (shape: [K] Strings, units: diagnostic messages).
 */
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
