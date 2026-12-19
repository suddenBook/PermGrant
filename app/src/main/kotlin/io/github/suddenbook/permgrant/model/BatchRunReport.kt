package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Encapsulates the full output of a batch audit (dry run) or permission-granting execution.
 *
 * @property timestampEpochMs Completion wall-clock timestamp (shape: scalar Long, units: Unix epoch milliseconds).
 * @property dryRun True for a read-only audit report, false for a mutating grant run (shape: scalar Boolean, units: flag).
 * @property cancelled True if execution stopped early due to user cancellation (shape: scalar Boolean, units: flag).
 * @property totalElapsedMs Total execution duration across all enabled stages (shape: scalar Long, units: milliseconds).
 * @property userIds Active user profile IDs evaluated (shape: [U] Ints, units: Android user IDs).
 * @property stageResults Per-stage metrics in execution order (shape: [S] StageExecutionResult, units: stage results).
 * @property appOpsFlushed True when cmd appops write-settings succeeded after a mutating run (shape: scalar Boolean, units: flag).
 * @property warnings Non-fatal environment or fallback notes emitted during execution (shape: [W] Strings, units: diagnostic messages).
 */
@Serializable
data class BatchRunReport(
    val timestampEpochMs: Long,
    val dryRun: Boolean,
    val cancelled: Boolean,
    val totalElapsedMs: Long,
    val userIds: List<Int>,
    val stageResults: List<StageExecutionResult>,
    val appOpsFlushed: Boolean,
    val warnings: List<String> = emptyList(),
)
