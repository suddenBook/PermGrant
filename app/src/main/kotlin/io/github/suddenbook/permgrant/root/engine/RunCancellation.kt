package io.github.suddenbook.permgrant.root.engine

/**
 * Tracks whether a run gave up work because its caller cancelled it. A cancel request that arrives when nothing is
 * left to skip never shows up here, which keeps a finished run from being reported as cancelled.
 */
class RunCancellation(private val isCancelled: () -> Boolean = { false }) {
    /** True once a loop stopped early because of the cancel request. */
    var stoppedWork: Boolean = false
        private set

    /** Asked by a loop before its next unit of work; a true answer is final for the rest of the run. */
    fun shouldStop(): Boolean {
        if (!stoppedWork && isCancelled()) stoppedWork = true
        return stoppedWork
    }
}
