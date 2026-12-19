package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId

/**
 * Contract implemented by each pluggable root permission audit and granting stage.
 */
interface PermissionStage {
    /** Unique identifier for this stage. */
    val stageId: StageId

    /** Executes this stage in either read-only audit mode or mutating grant mode across scoped users. */
    fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult
}
