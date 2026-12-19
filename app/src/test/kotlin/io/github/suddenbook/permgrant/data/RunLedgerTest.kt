package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.fakes.FakeRootSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins down the run book-keeping: one run at a time, and nothing from another run gets in. */
class RunLedgerTest {
    private val ledger = RunLedger()
    private val progress = FakeRootSession.sampleProgress(processed = 4)
    private val report = FakeRootSession.sampleReport(dryRun = true)

    @Test
    fun onlyOneRunIsActiveAtATimeAndIdsNeverRepeat() {
        val first = ledger.begin(dryRun = true)
        assertEquals(RunState.Running(first!!, dryRun = true), ledger.run.value)
        assertNull(ledger.begin(dryRun = false))

        ledger.finish(first, report)
        val second = ledger.begin(dryRun = false)

        assertNotEquals(first, second)
        assertEquals(RunState.Running(second!!, dryRun = false), ledger.run.value)
    }

    @Test
    fun progressForAnotherRunIsDropped() {
        val runId = ledger.begin(dryRun = true)!!

        ledger.onProgress(runId + 1, progress)
        assertNull(ledger.progress.value)

        ledger.onProgress(runId, progress)
        assertEquals(progress, ledger.progress.value)
    }

    @Test
    fun outcomeForAnotherRunIsDropped() {
        val first = ledger.begin(dryRun = true)!!
        ledger.fail(first, "root went away", rootLost = true)
        val second = ledger.begin(dryRun = false)!!

        ledger.finish(first, report)
        ledger.fail(first, "late failure", rootLost = false)

        assertEquals(RunState.Running(second, dryRun = false), ledger.run.value)
    }

    @Test
    fun progressIsClearedWhenTheRunEndsAndStaysClearedAfterwards() {
        val runId = ledger.begin(dryRun = true)!!
        ledger.onProgress(runId, progress)

        ledger.finish(runId, report)
        assertNull(ledger.progress.value)

        ledger.onProgress(runId, progress)
        assertNull(ledger.progress.value)
        assertEquals(RunState.Finished(report), ledger.run.value)
    }

    @Test
    fun cancelRequestNamesTheActiveRunAndNothingElse() {
        ledger.requestCancel()
        assertNull(ledger.cancelRequest.value)

        val first = ledger.begin(dryRun = false)!!
        ledger.requestCancel()
        assertEquals(first, ledger.cancelRequest.value)

        ledger.finish(first, report)
        val second = ledger.begin(dryRun = false)!!
        assertNotEquals(second, ledger.cancelRequest.value)
    }

    @Test
    fun failActiveEndsOnlyARunThatIsActive() {
        ledger.failActive("nothing to fail", rootLost = true)
        assertEquals(RunState.Idle, ledger.run.value)

        val runId = ledger.begin(dryRun = false)
        ledger.failActive("root went away", rootLost = true)

        assertEquals(RunState.Failed("root went away", rootLost = true), ledger.run.value)
        assertFalse(ledger.isRunActive)
        assertTrue(runId != null)
    }

    @Test
    fun clearPutsAnEndedRunAwayButLeavesAnActiveOneAlone() {
        val runId = ledger.begin(dryRun = true)!!
        ledger.clear()
        assertTrue(ledger.isRunActive)

        ledger.finish(runId, report)
        ledger.clear()
        assertEquals(RunState.Idle, ledger.run.value)
    }
}
