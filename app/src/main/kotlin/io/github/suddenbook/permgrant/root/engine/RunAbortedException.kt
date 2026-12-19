package io.github.suddenbook.permgrant.root.engine

/**
 * Signals that SystemServer died in the middle of a run. Every later call on the same Binder proxies would fail
 * too, so the run ends here instead of counting one failure per remaining call.
 */
class RunAbortedException(cause: Exception) :
    RuntimeException("SystemServer died (${describeError(cause)})", cause)
