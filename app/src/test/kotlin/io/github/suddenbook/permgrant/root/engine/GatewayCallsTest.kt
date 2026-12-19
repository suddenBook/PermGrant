package io.github.suddenbook.permgrant.root.engine

import android.os.DeadObjectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies how stages call gateways: a failure is counted and never replaced by a value, and a dead SystemServer
 * ends the run instead of being counted.
 */
class GatewayCallsTest {
    @Test
    fun returnsWhatAReadOrWriteProducedWithoutCountingAnything() {
        val metrics = StageMetricsBuilder(userId = 0)

        assertEquals(7, metrics.read("subject") { 7 })
        assertEquals(false, metrics.read("subject") { false })
        assertTrue(metrics.write("subject") { })
        assertEquals(0, metrics.build().failedCount)
    }

    @Test
    fun countsAFailedReadOrWriteWithItsSubjectAndYieldsNoValue() {
        val metrics = StageMetricsBuilder(userId = 0)

        assertNull(metrics.read<Int>("com.example.app | flags") { throw SecurityException("denied") })
        assertFalse(metrics.write("com.example.app | grant") { throw IllegalStateException("busy") })

        val built = metrics.build()
        assertEquals(2, built.failedCount)
        assertEquals(
            listOf(
                "com.example.app | flags -> SecurityException: denied",
                "com.example.app | grant -> IllegalStateException: busy",
            ),
            built.errorSamples,
        )
    }

    @Test
    fun abortsTheRunOnADeadSystemServerEvenWhenTheSignalIsWrapped() {
        val metrics = StageMetricsBuilder(userId = 0)

        assertThrows(RunAbortedException::class.java) { metrics.read<Int>("subject") { throw DeadObjectException() } }
        assertThrows(RunAbortedException::class.java) {
            metrics.write("subject") { throw IllegalStateException("wrapped", DeadObjectException()) }
        }
        val abort = assertThrows(RunAbortedException::class.java) {
            gatewayCall { throw RuntimeException(RuntimeException(DeadObjectException())) }
        }
        assertTrue(abort.cause is RuntimeException)
        assertEquals(0, metrics.build().failedCount)
    }

    @Test
    fun letsAnAbortFromAnInnerCallPassThroughUncounted() {
        val metrics = StageMetricsBuilder(userId = 0)
        val inner = RunAbortedException(DeadObjectException())

        val thrown = assertThrows(RunAbortedException::class.java) { metrics.read<Int>("subject") { throw inner } }

        assertSame(inner, thrown)
        assertEquals(0, metrics.build().failedCount)
    }

    @Test
    fun doesNotCatchErrorsThatAreNotExceptions() {
        val metrics = StageMetricsBuilder(userId = 0)

        assertThrows(AssertionError::class.java) { metrics.read<Int>("subject") { throw AssertionError("a bug") } }
        assertEquals(0, metrics.build().failedCount)
    }

    @Test
    fun handsBackTheFailureWhenTheCallerDecidesWhatItMeans() {
        val failure = gatewayCall<Int> { throw IllegalArgumentException("bad uid") }
        assertTrue(failure.isFailure)
        assertEquals("IllegalArgumentException: bad uid", describeError(failure.exceptionOrNull()!!))

        assertEquals(3, gatewayCall { 3 }.getOrNull())
    }
}
