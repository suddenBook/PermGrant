package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.flow.StateFlow

/**
 * The one connection to the root service, shared by the whole process.
 *
 * ViewModels attach for as long as they live. The session keeps the service bound while someone is attached or a
 * run is under way, so a grant is not cut short because the screen went away. It does not outlive the app process:
 * the root process ends with it, and a run in progress stops where it was. Every function is meant to be called on
 * the main thread.
 */
interface RootSession {
    val connection: StateFlow<RootConnectionState>

    val run: StateFlow<RunState>

    /** Latest progress of the active run; null whenever no run is active. */
    val progress: StateFlow<StageProgressUpdate?>

    /** Registers one more ViewModel that depends on the session. */
    fun attach()

    /** Takes back one [attach]. Once nobody is attached and no run is active, the root service is let go. */
    fun detach()

    /** Probes for root, binds the service and inspects the device; also what a retry does. */
    fun connect()

    /**
     * Starts a run unless one is active. The run counts as started from this call on, so [cancelRun] applies to
     * it even while the service is still being bound.
     */
    fun startRun(config: RunConfiguration)

    /** Asks the active run to stop at its next safe point. */
    fun cancelRun()

    /** Fetches every installed package the root service can see. */
    suspend fun loadExclusionCandidates(): Result<List<ExclusionAppCandidate>>
}
