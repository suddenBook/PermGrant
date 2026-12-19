package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageExecutionResult

/**
 * Signals that SystemServer died in the middle of a run. Every later call on the same Binder proxies would fail
 * too, so the run ends here instead of counting one failure per remaining call.
 */
class RunAbortedException(cause: Exception) :
    RuntimeException("SystemServer died (${describeError(cause)})", cause) {
    /** What the interrupted stage had counted until then, so that changes already made stay in the report. */
    var partialStage: StageExecutionResult? = null
}
