package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.BatchRunReport

/** Where the single audit or grant run stands, as the UI process sees it. */
sealed interface RunState {
    /** No run has been started, or the outcome of the last one has been seen and put away. */
    data object Idle : RunState

    /** A run was started and its outcome has not arrived yet. */
    data class Running(val runId: Int, val dryRun: Boolean) : RunState

    /** The run ended with a report, which also covers runs the user cancelled. */
    data class Finished(val report: BatchRunReport) : RunState

    /**
     * The run ended without a report. [rootLost] tells that the root process went away while it had the run, so
     * a grant may have been applied only in part.
     */
    data class Failed(val message: String, val rootLost: Boolean) : RunState
}
