package io.github.suddenbook.permgrant.ui

import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState

/** UI state of a device with root connected and settings loaded, ready to start a run. */
internal fun connectedUiState(hyperOs: HyperOsInfo? = null) = PermGrantUiState(
    rootState = RootConnectionState.Connected(
        RootEnvironmentInfo(
            isRootAvailable = true,
            uid = 0,
            rootBackendName = "KernelSU 3.4.2",
            sdkInt = 37,
            androidRelease = "17",
            activeUserIds = listOf(0),
            ecmSupported = true,
            hyperOs = hyperOs,
        ),
    ),
    settingsLoaded = true,
)

/** An audit report with one stage for user 0; the stage has [pending] items waiting. */
internal fun auditReport(timestampEpochMs: Long = 1_700_000_000_000L, pending: Int = 12) = BatchRunReport(
    timestampEpochMs = timestampEpochMs,
    dryRun = true,
    cancelled = false,
    totalElapsedMs = 820L,
    userIds = listOf(0),
    stageResults = listOf(
        StageExecutionResult(
            stageId = StageId.RUNTIME_PERMISSIONS,
            dryRun = true,
            elapsedMs = 300L,
            perUserMetrics = listOf(
                StageUserMetrics(
                    userId = 0,
                    packagesEvaluated = 50,
                    actionableCount = pending,
                    alreadyCleanCount = 50 - pending,
                ),
            ),
        ),
    ),
    appOpsFlushed = false,
)
