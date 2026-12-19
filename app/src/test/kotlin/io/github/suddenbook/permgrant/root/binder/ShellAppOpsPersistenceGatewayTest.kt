package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.ProcessCommandRunner.CommandResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Verifies that the forced AppOps write runs only on releases that do not persist modes by themselves.
 */
class ShellAppOpsPersistenceGatewayTest {
    @Test
    fun reportsSuccessWithoutRunningAnythingWhereThePlatformPersistsModesItself() {
        for (sdkInt in listOf(35, 36, 37)) {
            var commandRuns = 0
            val gateway = ShellAppOpsPersistenceGateway(sdkInt = sdkInt) {
                commandRuns++
                CommandResult(exitCode = 1, output = "", timedOut = false)
            }

            assertTrue(gateway.flushAppOpsSettings())
            assertEquals(0, commandRuns)
        }
    }

    @Test
    fun forcesTheWriteOnOlderReleasesAndReportsItsOutcome() {
        for (sdkInt in listOf(33, 34)) {
            var commandRuns = 0
            val succeeding = ShellAppOpsPersistenceGateway(sdkInt = sdkInt) {
                commandRuns++
                CommandResult(exitCode = 0, output = "", timedOut = false)
            }
            assertTrue(succeeding.flushAppOpsSettings())
            assertEquals(1, commandRuns)

            val failing = ShellAppOpsPersistenceGateway(sdkInt = sdkInt) {
                CommandResult(exitCode = 255, output = "Error", timedOut = false)
            }
            assertFalse(failing.flushAppOpsSettings())

            val hanging = ShellAppOpsPersistenceGateway(sdkInt = sdkInt) {
                CommandResult(exitCode = -1, output = "", timedOut = true)
            }
            assertFalse(hanging.flushAppOpsSettings())

            val unavailable = ShellAppOpsPersistenceGateway(sdkInt = sdkInt) { throw IOException("no such file") }
            assertFalse(unavailable.flushAppOpsSettings())
        }
    }
}
