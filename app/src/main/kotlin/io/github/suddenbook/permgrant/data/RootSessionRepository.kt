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
    /**
     * Binds to the privileged root service and inspects the device root environment.
     *
     * @return Result containing RootEnvironmentInfo or a failure when root is unavailable (shape: scalar Result<RootEnvironmentInfo>, units: environment info).
     */
    suspend fun connectAndInspect(): Result<RootEnvironmentInfo>

    /**
     * Loads deduplicated installed-app candidates across all active users for the Exclusions tab.
     *
     * @return Result containing sorted exclusion candidates (shape: scalar Result<List<ExclusionAppCandidate>>, units: app candidates).
     */
    suspend fun listExclusionCandidates(): Result<List<ExclusionAppCandidate>>

    /**
     * Executes an audit (dry run) or mutating grant run inside the privileged root service.
     *
     * @param config Selected scope, stage toggles, and dryRun flag (shape: scalar RunConfiguration, units: configuration record).
     * @param onProgress Streaming callback invoked as stages advance (shape: function (StageProgressUpdate) -> Unit, units: progress event).
     * @return Result containing the completed BatchRunReport (shape: scalar Result<BatchRunReport>, units: report record).
     */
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
