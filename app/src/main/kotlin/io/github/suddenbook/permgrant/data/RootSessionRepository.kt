package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate

/**
 * UI-process repository contract bridging Compose state to the privileged uid=0 RootService.
 */
interface RootSessionRepository {
    /** Binds to the privileged root service and inspects the device root environment. */
    suspend fun connectAndInspect(): Result<RootEnvironmentInfo>

    /** Loads deduplicated installed-app candidates across all active users for the Exclusions tab. */
    suspend fun listExclusionCandidates(): Result<List<ExclusionAppCandidate>>

    /** Executes an audit (dry run) or mutating grant run inside the privileged root service. */
    suspend fun executeRun(
        config: RunConfiguration,
        onProgress: (StageProgressUpdate) -> Unit,
    ): Result<BatchRunReport>

    /**
     * Requests cooperative cancellation of the currently running audit or grant job.
     */
    suspend fun cancelActiveRun()

    /**
     * Unbinds the root service connection cleanly when no longer needed.
     */
    suspend fun disconnect()
}
