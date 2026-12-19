package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.engine.AppOpModeEnforcer.Outcome
import io.github.suddenbook.permgrant.root.engine.AppOpModeEnforcer.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the per-user counters every stage reports through, and the bound on the error samples they keep.
 */
class StageMetricsBuilderTest {
    @Test
    fun countsEveryFailureButKeepsOnlyTenSamples() {
        val builder = StageMetricsBuilder(userId = 0)
        repeat(25) { index -> builder.fail("failure $index") }

        val metrics = builder.build()
        assertEquals(25, metrics.failedCount)
        assertEquals((0 until 10).map { "failure $it" }, metrics.errorSamples)
    }

    @Test
    fun cutsAnErrorSampleAtTwoHundredFortyCharacters() {
        val builder = StageMetricsBuilder(userId = 0)
        builder.fail("x".repeat(240))
        builder.fail("y".repeat(241))
        builder.fail("com.example.app | op", IllegalStateException("z".repeat(1000)))

        val samples = builder.build().errorSamples
        assertEquals("x".repeat(240), samples[0])
        assertEquals("y".repeat(239) + "…", samples[1])
        assertEquals(240, samples[2].length)
        assertTrue(samples[2].startsWith("com.example.app | op -> IllegalStateException: zzz"))
    }

    @Test
    fun booksEveryEnforcerOutcomeUnderItsOwnCounter() {
        val builder = StageMetricsBuilder(userId = 10)
        builder.record(Outcome(Status.ALREADY_ALLOWED), "com.example.app", "RUN_IN_BACKGROUND")
        builder.record(Outcome(Status.WOULD_GRANT), "com.example.app", "RUN_IN_BACKGROUND")
        builder.record(Outcome(Status.GRANTED), "com.example.app", "RUN_IN_BACKGROUND")
        builder.record(Outcome(Status.GRANTED, uidConflictFixed = true), "com.example.app", "WRITE_SETTINGS")
        builder.record(Outcome(Status.FOLLOWS_PERMISSION), "com.example.app", "CAMERA")
        builder.record(Outcome(Status.FAILED, errorMessage = "mode stayed at 1"), "com.example.app", "WRITE_SETTINGS")

        assertEquals(
            StageUserMetrics(
                userId = 10,
                actionableCount = 3,
                alreadyCleanCount = 1,
                uidConflictsFixedCount = 1,
                expectedSkippedCount = 1,
                failedCount = 1,
                breakdownByKey = mapOf("FOLLOWS_PERMISSION" to 1, "RUN_IN_BACKGROUND" to 2, "WRITE_SETTINGS" to 1),
                errorSamples = listOf("com.example.app | WRITE_SETTINGS -> mode stayed at 1"),
            ),
            builder.build(),
        )
    }

    @Test
    fun talliesBreakdownKeysOnlyWhereOneIsGiven() {
        val builder = StageMetricsBuilder(userId = 0)
        builder.packageEvaluated()
        builder.packageEvaluated()
        builder.clean()
        builder.actionable()
        builder.actionable("KEY")
        builder.skipped()
        builder.skipped("WHY")
        builder.skipped("WHY")
        builder.allowlisted()
        builder.flagsCleared()

        assertEquals(
            StageUserMetrics(
                userId = 0,
                packagesEvaluated = 2,
                actionableCount = 2,
                alreadyCleanCount = 1,
                allowlistedCount = 1,
                flagsClearedCount = 1,
                expectedSkippedCount = 3,
                breakdownByKey = mapOf("KEY" to 1, "WHY" to 2),
            ),
            builder.build(),
        )
    }
}
