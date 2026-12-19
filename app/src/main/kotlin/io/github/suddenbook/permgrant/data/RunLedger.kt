package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Book-keeping for the single run the session allows at a time.
 *
 * Every run gets its own id. Progress and outcomes are only accepted for the run that is active, which is what
 * keeps a late callback of an earlier run from leaking into the next one. Not thread-safe: the session confines
 * it to the main thread.
 */
internal class RunLedger {
    private val _run = MutableStateFlow<RunState>(RunState.Idle)
    private val _progress = MutableStateFlow<StageProgressUpdate?>(null)
    private val _cancelRequest = MutableStateFlow<Int?>(null)
    private var lastRunId = 0

    val run: StateFlow<RunState> = _run.asStateFlow()

    val progress: StateFlow<StageProgressUpdate?> = _progress.asStateFlow()

    /** Id of the run the user asked to stop, for whoever has to pass the request on to the root service. */
    val cancelRequest: StateFlow<Int?> = _cancelRequest.asStateFlow()

    val isRunActive: Boolean
        get() = activeRunId != null

    private val activeRunId: Int?
        get() = (_run.value as? RunState.Running)?.runId

    /** Starts a run and returns its id, or null when one is already active. */
    fun begin(dryRun: Boolean): Int? {
        if (isRunActive) return null
        val runId = ++lastRunId
        _run.value = RunState.Running(runId, dryRun)
        return runId
    }

    /** Records that the active run should stop; does nothing when no run is active. */
    fun requestCancel() {
        activeRunId?.let { _cancelRequest.value = it }
    }

    fun onProgress(runId: Int, update: StageProgressUpdate) {
        if (runId == activeRunId) _progress.value = update
    }

    fun finish(runId: Int, report: BatchRunReport) {
        end(runId, RunState.Finished(report))
    }

    fun fail(runId: Int, message: String, rootLost: Boolean) {
        end(runId, RunState.Failed(message, rootLost))
    }

    /** Fails whatever run is active, for failures that are not tied to one run id. */
    fun failActive(message: String, rootLost: Boolean) {
        activeRunId?.let { fail(it, message, rootLost) }
    }

    /** Puts the outcome of an ended run away; an active run is left alone. */
    fun clear() {
        if (!isRunActive) _run.value = RunState.Idle
    }

    private fun end(runId: Int, outcome: RunState) {
        if (runId != activeRunId) return
        _progress.value = null
        _run.value = outcome
    }
}
