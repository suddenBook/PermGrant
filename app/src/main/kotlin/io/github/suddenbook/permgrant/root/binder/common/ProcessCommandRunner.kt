package io.github.suddenbook.permgrant.root.binder.common

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Executes short-lived root subprocess commands with a wall-clock timeout and a bounded capture of their output.
 */
object ProcessCommandRunner {
    /** Outcome captured from a bounded subprocess execution. */
    data class CommandResult(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean,
        val outputTruncated: Boolean = false,
    )

    /**
     * Runs a command without stdin and with stderr merged into stdout. A reader thread drains the pipe so the child
     * never blocks on it, and passes what it kept to the caller through a future, so the two threads share no buffer.
     */
    fun run(
        vararg command: String,
        timeoutSeconds: Long = PermissionFlagConstants.PROCESS_TIMEOUT_SECONDS,
        maxOutputBytes: Int = MAX_OUTPUT_BYTES,
    ): CommandResult {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .redirectInput(ProcessBuilder.Redirect.from(File(NULL_DEVICE)))
            .start()
        try {
            val capture = FutureTask { captureOutput(process.inputStream, maxOutputBytes) }
            Thread(capture, "command-output").apply { isDaemon = true }.start()

            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly().waitFor(KILL_GRACE_SECONDS, TimeUnit.SECONDS)
            }
            val captured = try {
                capture.get(OUTPUT_HANDOVER_SECONDS, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                null
            } catch (_: ExecutionException) {
                null
            }
            return CommandResult(
                exitCode = if (finished) process.exitValue() else -1,
                output = captured?.text.orEmpty(),
                timedOut = !finished,
                outputTruncated = captured?.truncated ?: true,
            )
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private class CapturedOutput(val text: String, val truncated: Boolean)

    /** Reads the stream to its end, keeping at most [maxBytes] and discarding the rest. */
    private fun captureOutput(stream: InputStream, maxBytes: Int): CapturedOutput {
        val kept = ByteArrayOutputStream()
        var truncated = false
        try {
            stream.use { input ->
                val chunk = ByteArray(READ_CHUNK_BYTES)
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    val room = maxBytes - kept.size()
                    if (read > room) truncated = true
                    if (room > 0) kept.write(chunk, 0, minOf(read, room))
                }
            }
        } catch (_: IOException) {
            // The pipe closes under the reader when the child is killed; what arrived until then is the output.
        }
        return CapturedOutput(kept.toString(Charsets.UTF_8.name()), truncated)
    }

    private const val NULL_DEVICE: String = "/dev/null"
    private const val MAX_OUTPUT_BYTES: Int = 16 * 1024 * 1024
    private const val READ_CHUNK_BYTES: Int = 8192
    private const val KILL_GRACE_SECONDS: Long = 1L
    private const val OUTPUT_HANDOVER_SECONDS: Long = 2L
}
