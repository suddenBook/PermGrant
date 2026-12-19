package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId

/**
 * Contract implemented by each pluggable root permission audit and granting stage.
 */
interface PermissionStage {
    /** Unique identifier for this stage (shape: scalar StageId, units: enum identifier). */
    val stageId: StageId

    /**
     * Executes this stage in either read-only audit mode or mutating grant mode across scoped users.
     *
     * @param context Preloaded packages, AppOps catalog, configuration, and cancellation signal (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Callback invoked as packages complete per user (shape: function (userId, processed, total) -> Unit, units: progress event).
     * @return Per-user counters and timing for this stage (shape: scalar StageExecutionResult, units: stage result).
     */
    fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult
}
