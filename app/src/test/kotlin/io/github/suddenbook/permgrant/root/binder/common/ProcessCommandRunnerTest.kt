package io.github.suddenbook.permgrant.root.binder.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Verifies that subprocesses get no stdin, cannot stall on their own output, and are cut off at the timeout.
 */
class ProcessCommandRunnerTest {
    @Before
    fun requireShell() {
        assumeTrue("needs a POSIX shell", File(SHELL).canExecute())
    }

    @Test
    fun givesTheChildAnEmptyStandardInput() {
        val result = ProcessCommandRunner.run(SHELL, "-c", "cat; echo end-of-input", timeoutSeconds = 20L)

        assertEquals(0, result.exitCode)
        assertEquals("end-of-input", result.output.trim())
        assertFalse(result.timedOut)
        assertFalse(result.outputTruncated)
    }

    @Test
    fun capturesStandardErrorTogetherWithStandardOutputAndTheExitCode() {
        val script = "echo to-out; echo to-err 1>&2; exit 3"
        val result = ProcessCommandRunner.run(SHELL, "-c", script, timeoutSeconds = 20L)

        assertEquals(3, result.exitCode)
        assertEquals(setOf("to-out", "to-err"), result.output.lines().filter { it.isNotBlank() }.toSet())
    }

    @Test
    fun keepsOnlyTheAllowedAmountOfOutputWithoutStallingTheChild() {
        val result = ProcessCommandRunner.run(
            SHELL,
            "-c",
            "head -c 300000 /dev/zero | tr '\\0' 'x'; echo finished",
            timeoutSeconds = 20L,
            maxOutputBytes = 1000,
        )

        assertEquals(0, result.exitCode)
        assertFalse(result.timedOut)
        assertTrue(result.outputTruncated)
        assertEquals("x".repeat(1000), result.output)
    }

    @Test
    fun killsACommandThatOutlivesItsTimeoutAndKeepsWhatItPrinted() {
        val result = ProcessCommandRunner.run(SHELL, "-c", "echo started; exec sleep 30", timeoutSeconds = 1L)

        assertTrue(result.timedOut)
        assertEquals(-1, result.exitCode)
        assertEquals("started", result.output.trim())
    }

    private companion object {
        const val SHELL = "/bin/sh"
    }
}
