package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate

/**
 * The bound root service as the session sees it: typed, suspending and safe to call from the main thread.
 *
 * Answers that travel through a pipe come back as the envelope the service wrote. Null stands for a pipe that
 * ended without a complete envelope, which means the root process went away.
 */
internal interface RootServiceClient {
    suspend fun environmentInfo(): RootEnvironmentInfo

    suspend fun exclusionCandidates(): IpcEnvelope<List<ExclusionAppCandidate>>?

    /** Starts the run and suspends until its outcome has arrived. [onProgress] is called on arbitrary threads. */
    suspend fun run(
        runId: Int,
        config: RunConfiguration,
        onProgress: (runId: Int, update: StageProgressUpdate) -> Unit,
    ): IpcEnvelope<BatchRunReport>?

    /** Asks the service to stop that run. */
    suspend fun cancelRun(runId: Int)
}
