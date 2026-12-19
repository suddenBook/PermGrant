package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.data.RootSession
import io.github.suddenbook.permgrant.data.RunState
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.model.StageUserMetrics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Scriptable root session for ViewModel tests: it records what the ViewModel asks for, and the test decides what
 * the connection looks like and how and when a run ends.
 */
class FakeRootSession : RootSession {
    private val _connection = MutableStateFlow<RootConnectionState>(RootConnectionState.Checking)
    private val _run = MutableStateFlow<RunState>(RunState.Idle)
    private val _progress = MutableStateFlow<StageProgressUpdate?>(null)
    private var lastRunId = 0

    override val connection: StateFlow<RootConnectionState> = _connection.asStateFlow()
    override val run: StateFlow<RunState> = _run.asStateFlow()
    override val progress: StateFlow<StageProgressUpdate?> = _progress.asStateFlow()

    /** What the next connect() leads to. */
    var connectOutcome: RootConnectionState = RootConnectionState.Connected(sampleEnvironment())

    var candidatesResult: Result<List<ExclusionAppCandidate>> = Result.success(
        listOf(
            ExclusionAppCandidate("com.example.alpha", isSystemApp = false, userIds = listOf(0)),
            ExclusionAppCandidate("com.android.systemtool", isSystemApp = true, userIds = listOf(0, 10)),
        ),
    )

    /** Every call the ViewModel made, in order, by function name. */
    val calls = mutableListOf<String>()

    /** Configurations of the runs that were accepted. */
    val startedRuns = mutableListOf<RunConfiguration>()

    /** Ids of the runs that were active when a cancel arrived. */
    val cancelledRunIds = mutableListOf<Int>()

    override fun attach() {
        calls += "attach"
    }

    override fun detach() {
        calls += "detach"
    }

    override fun connect() {
        calls += "connect"
        _connection.value = connectOutcome
    }

    override fun startRun(config: RunConfiguration) {
        calls += "startRun"
        if (_run.value is RunState.Running) return
        startedRuns += config
        _run.value = RunState.Running(++lastRunId, config.dryRun)
    }

    override fun cancelRun() {
        calls += "cancelRun"
        (_run.value as? RunState.Running)?.let { cancelledRunIds += it.runId }
    }

    override suspend fun loadExclusionCandidates(): Result<List<ExclusionAppCandidate>> {
        calls += "loadExclusionCandidates"
        return candidatesResult
    }

    fun setConnection(state: RootConnectionState) {
        _connection.value = state
    }

    fun reportProgress(update: StageProgressUpdate) {
        _progress.value = update
    }

    /** Ends the active run with a report; by default one that matches the mode the run was started in. */
    fun finishRun(report: BatchRunReport = sampleReport(dryRun = (_run.value as RunState.Running).dryRun)) {
        _progress.value = null
        _run.value = RunState.Finished(report)
    }

    fun failRun(message: String, rootLost: Boolean) {
        _progress.value = null
        _run.value = RunState.Failed(message, rootLost)
    }

    companion object {
        fun sampleEnvironment(): RootEnvironmentInfo = RootEnvironmentInfo(
            isRootAvailable = true,
            uid = 0,
            rootBackendName = "KernelSU 3.4.2",
            sdkInt = 37,
            androidRelease = "17",
            activeUserIds = listOf(0, 10),
            ecmSupported = true,
        )

        /** A one-stage report with [actionable] pending or updated items. */
        fun sampleReport(dryRun: Boolean, actionable: Int = 5, cancelled: Boolean = false): BatchRunReport =
            BatchRunReport(
                timestampEpochMs = 1_700_000_000_000L,
                dryRun = dryRun,
                cancelled = cancelled,
                totalElapsedMs = 420L,
                userIds = listOf(0),
                stageResults = listOf(
                    StageExecutionResult(
                        stageId = StageId.RUNTIME_PERMISSIONS,
                        dryRun = dryRun,
                        elapsedMs = 120L,
                        perUserMetrics = listOf(
                            StageUserMetrics(
                                userId = 0,
                                packagesEvaluated = 2,
                                actionableCount = actionable,
                                alreadyCleanCount = 10,
                            ),
                        ),
                    ),
                ),
                appOpsFlushed = !dryRun,
            )

        fun sampleProgress(processed: Int, total: Int = 10): StageProgressUpdate = StageProgressUpdate(
            stageIndex = 0,
            totalStages = 1,
            stageId = StageId.RUNTIME_PERMISSIONS,
            currentUserId = 0,
            processedPackages = processed,
            totalPackages = total,
        )
    }
}
