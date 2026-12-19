package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.data.RootSessionRepository
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.model.StageUserMetrics

/**
 * Controllable fake RootSessionRepository for deterministic ViewModel and Compose UI testing.
 */
class FakeRootSessionRepository : RootSessionRepository {
    var environmentResult: Result<RootEnvironmentInfo> = Result.success(
        RootEnvironmentInfo(
            isRootAvailable = true,
            uid = 0,
            rootBackendName = "KernelSU 3.4.2",
            sdkInt = 37,
            androidRelease = "17",
            activeUserIds = listOf(0, 10),
            ecmSupported = true,
        ),
    )

    var candidatesResult: Result<List<ExclusionAppCandidate>> = Result.success(
        listOf(
            ExclusionAppCandidate("com.example.alpha", isSystemApp = false, userIds = listOf(0)),
            ExclusionAppCandidate("com.android.systemtool", isSystemApp = true, userIds = listOf(0, 10)),
        ),
    )

    var lastRunConfig: RunConfiguration? = null
    var cancelCallCount: Int = 0
    var disconnectCallCount: Int = 0

    var runHandler: suspend (RunConfiguration, (StageProgressUpdate) -> Unit) -> Result<BatchRunReport> =
        { config, onProgress ->
            onProgress(
                StageProgressUpdate(
                    stageIndex = 0,
                    totalStages = 1,
                    stageId = StageId.RUNTIME_PERMISSIONS,
                    currentUserId = 0,
                    processedPackages = 2,
                    totalPackages = 2,
                ),
            )
            Result.success(
                BatchRunReport(
                    timestampEpochMs = 1_700_000_000_000L,
                    dryRun = config.dryRun,
                    cancelled = false,
                    totalElapsedMs = 420L,
                    userIds = listOf(0),
                    stageResults = listOf(
                        StageExecutionResult(
                            stageId = StageId.RUNTIME_PERMISSIONS,
                            dryRun = config.dryRun,
                            elapsedMs = 120L,
                            perUserMetrics = listOf(
                                StageUserMetrics(
                                    userId = 0,
                                    packagesEvaluated = 2,
                                    actionableCount = 5,
                                    alreadyCleanCount = 10,
                                ),
                            ),
                        ),
                    ),
                    appOpsFlushed = !config.dryRun,
                ),
            )
        }

    override suspend fun connectAndInspect(): Result<RootEnvironmentInfo> = environmentResult

    override suspend fun listExclusionCandidates(): Result<List<ExclusionAppCandidate>> = candidatesResult

    override suspend fun executeRun(
        config: RunConfiguration,
        onProgress: (StageProgressUpdate) -> Unit,
    ): Result<BatchRunReport> {
        lastRunConfig = config
        return runHandler(config, onProgress)
    }

    override suspend fun cancelActiveRun() {
        cancelCallCount++
    }

    override suspend fun disconnect() {
        disconnectCallCount++
    }
}
