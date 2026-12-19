package io.github.suddenbook.permgrant.root.engine

import android.os.DeadObjectException

private const val MAX_CAUSE_DEPTH = 8

/**
 * Runs one gateway call and hands back its value or its failure, so that the caller decides what a failure means
 * and never receives a made-up value. A dead SystemServer is not a failure to weigh: it aborts the run.
 */
internal inline fun <T> gatewayCall(call: () -> T): Result<T> = try {
    Result.success(call())
} catch (abort: RunAbortedException) {
    throw abort
} catch (error: Exception) {
    if (revealsDeadSystemServer(error)) throw RunAbortedException(error)
    Result.failure(error)
}

/** Runs a gateway read. A failure is counted against [subject] and yields null. */
internal inline fun <T : Any> StageMetricsBuilder.read(subject: String, call: () -> T): T? =
    gatewayCall(call).getOrElse { error ->
        fail(subject, error)
        null
    }

/** Runs a gateway write. A failure is counted against [subject] and yields false. */
internal inline fun StageMetricsBuilder.write(subject: String, call: () -> Unit): Boolean =
    gatewayCall(call).fold(
        onSuccess = { true },
        onFailure = { error ->
            fail(subject, error)
            false
        },
    )

/** Renders an error the way every error sample and warning shows it. */
internal fun describeError(error: Throwable): String = "${error.javaClass.simpleName}: ${error.message}"

/** Looks through wrapping exceptions for the Binder signal that the remote process is gone. */
internal fun revealsDeadSystemServer(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(MAX_CAUSE_DEPTH).any { it is DeadObjectException }
