package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.data.RootServiceClient
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.CompletableDeferred

/**
 * Stands in for the bound root service in session tests. A run stays open until the test answers it, so the test
 * controls the order in which progress, cancellation and the outcome arrive.
 */
internal class FakeRootServiceClient(
    var environment: RootEnvironmentInfo = FakeRootSession.sampleEnvironment(),
) : RootServiceClient {
    /** One run the session handed over, with the means to report progress for it and to answer it. */
    class Exchange(
        val runId: Int,
        val config: RunConfiguration,
        val onProgress: (runId: Int, update: StageProgressUpdate) -> Unit,
    ) {
        val answer = CompletableDeferred<IpcEnvelope<BatchRunReport>?>()
    }

    var environmentFailure: Exception? = null
    var environmentCalls = 0

    /** When set, inspecting the device waits until the test completes it. */
    var environmentGate: CompletableDeferred<Unit>? = null

    var candidatesAnswer: IpcEnvelope<List<ExclusionAppCandidate>>? = IpcEnvelope(
        payload = listOf(ExclusionAppCandidate("com.example.alpha", isSystemApp = false, userIds = listOf(0))),
    )
    var candidatesFailure: Exception? = null

    val exchanges = mutableListOf<Exchange>()
    val cancelledRunIds = mutableListOf<Int>()
    var cancelFailure: Exception? = null

    override suspend fun environmentInfo(): RootEnvironmentInfo {
        environmentCalls++
        environmentGate?.await()
        environmentFailure?.let { throw it }
        return environment
    }

    override suspend fun exclusionCandidates(): IpcEnvelope<List<ExclusionAppCandidate>>? {
        candidatesFailure?.let { throw it }
        return candidatesAnswer
    }

    override suspend fun run(
        runId: Int,
        config: RunConfiguration,
        onProgress: (runId: Int, update: StageProgressUpdate) -> Unit,
    ): IpcEnvelope<BatchRunReport>? {
        val exchange = Exchange(runId, config, onProgress)
        exchanges += exchange
        return exchange.answer.await()
    }

    override suspend fun cancelRun(runId: Int) {
        cancelFailure?.let { throw it }
        cancelledRunIds += runId
    }
}
