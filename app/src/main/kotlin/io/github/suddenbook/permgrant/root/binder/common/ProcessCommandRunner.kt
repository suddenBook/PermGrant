package io.github.suddenbook.permgrant.root.binder.common

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import java.util.concurrent.TimeUnit

/**
 * Executes short-lived root subprocess commands with bounded wall-clock timeouts and stream cleanup.
 */
object ProcessCommandRunner {
    /**
     * Outcome captured from a bounded subprocess execution.
     *
     * @property exitCode Process exit code or -1 on timeout (shape: scalar Int, units: POSIX exit status).
     * @property output Merged UTF-8 stdout and stderr captured before exit (shape: scalar String, units: UTF-8 text).
     * @property timedOut True when the subprocess exceeded the deadline and was forcibly terminated (shape: scalar Boolean, units: flag).
     */
    data class CommandResult(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean,
    )

    /**
     * Launches a command with merged stdout/stderr, drains output off-thread, and enforces a strict timeout.
     *
     * @param command Command binary followed by arguments (shape: [K] Strings, units: argv tokens).
     * @param timeoutSeconds Maximum duration before forcible termination (shape: scalar Long, units: seconds).
     * @return Captured exit status, text output, and timeout indicator (shape: scalar CommandResult, units: command result).
     */
    fun run(
        vararg command: String,
        timeoutSeconds: Long = PermissionFlagConstants.PROCESS_TIMEOUT_SECONDS,
    ): CommandResult {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
        val outputBuffer = StringBuilder()
        val readerThread = Thread {
            runCatching {
                process.inputStream.bufferedReader().use { reader ->
                    val chunk = CharArray(4096)
                    while (true) {
                        val read = reader.read(chunk)
                        if (read < 0) break
                        outputBuffer.append(chunk, 0, read)
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
        }
        runCatching { readerThread.join(1_000L) }

        return CommandResult(
            exitCode = if (finished) process.exitValue() else -1,
            output = outputBuffer.toString(),
            timedOut = !finished,
        )
    }
}
