package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.fakes.FakeRootServiceClient
import io.github.suddenbook.permgrant.fakes.FakeRootServiceLink
import io.github.suddenbook.permgrant.fakes.FakeRootSession
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RunConfiguration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drives the session against a fake libsu link: connecting, binds that are slow, refused or late, the rule for
 * letting the service go, and the life of a run including cancellation and loss of the root process.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultRootSessionTest {
    private val link = FakeRootServiceLink()
    private val client = FakeRootServiceClient()
    private val audit = RunConfiguration(dryRun = true)
    private val grant = RunConfiguration(dryRun = false)

    @Test
    fun connectProbesForRootBindsAndInspects() = runTest {
        val session = newSession()
        session.attach()
        session.connect()
        runCurrent()

        assertEquals(RootConnectionState.Checking, session.connection.value)
        assertEquals(1, link.probeCount)
        assertEquals(1, link.bindCount)

        link.answerBind(client)
        runCurrent()

        assertEquals(RootConnectionState.Connected(client.environment), session.connection.value)
    }

    @Test
    fun connectDoesNothingWhileNobodyNeedsTheService() = runTest {
        val session = newSession()
        session.connect()
        runCurrent()

        assertEquals(0, link.probeCount)
        assertEquals(0, link.bindCount)
    }

    @Test
    fun connectLeavesALiveConnectionAlone() = runTest {
        val session = connectedSession()
        session.connect()
        runCurrent()

        assertEquals(1, client.environmentCalls)
        assertEquals(1, link.bindCount)
        assertTrue(session.connection.value is RootConnectionState.Connected)
    }

    @Test
    fun deniedRootIsReportedAndNothingIsBound() = runTest {
        link.rootGranted = false
        val session = newSession()
        session.attach()
        session.connect()
        runCurrent()

        assertTrue(session.connection.value is RootConnectionState.Unavailable)
        assertEquals(0, link.bindCount)
    }

    @Test
    fun bindThatTimesOutIsWaitedForAgainInsteadOfRequestedTwice() = runTest {
        val session = newSession()
        session.attach()
        session.connect()
        advancePastBindTimeout()
        assertTrue(session.connection.value is RootConnectionState.Unavailable)

        session.connect()
        runCurrent()
        assertEquals(RootConnectionState.Checking, session.connection.value)
        assertEquals(1, link.bindCount)

        link.answerBind(client)
        runCurrent()
        assertEquals(RootConnectionState.Connected(client.environment), session.connection.value)
        assertEquals(1, link.bindCount)
    }

    @Test
    fun bindAnsweredAfterTheTimeoutStillConnects() = runTest {
        val session = newSession()
        session.attach()
        session.connect()
        advancePastBindTimeout()

        link.answerBind(client)
        runCurrent()

        assertEquals(RootConnectionState.Connected(client.environment), session.connection.value)
        assertEquals(1, client.environmentCalls)
    }

    @Test
    fun bindAnsweredAfterEveryoneLeftIsGivenUpAtOnce() = runTest {
        val session = newSession()
        session.attach()
        session.connect()
        runCurrent()
        session.detach()

        link.answerBind(client)
        runCurrent()

        assertEquals(1, link.unbindCount)
        assertEquals(0, client.environmentCalls)
        assertEquals(RootConnectionState.Checking, session.connection.value)
    }

    @Test
    fun bindAnsweredFromInsideTheCallIsInspectedExactlyOnce() = runTest {
        // Everything runs in place here, the way it does on the real main thread.
        val session = newSession(UnconfinedTestDispatcher(testScheduler))
        link.clientForImmediateAnswer = client
        session.attach()
        session.connect()

        assertEquals(RootConnectionState.Connected(client.environment), session.connection.value)
        assertEquals(1, client.environmentCalls)
        assertEquals(1, link.bindCount)
    }

    @Test
    fun inspectionThatFailsRightAwayIsNotRepeatedByTheBindAnswer() = runTest {
        // Runs in place, so the waiting attempt has already finished when the bind answer returns.
        val session = newSession(UnconfinedTestDispatcher(testScheduler))
        client.environmentFailure = IllegalStateException("inspection broke")
        session.attach()
        session.connect()
        link.answerBind(client)

        assertEquals(RootConnectionState.Unavailable("inspection broke"), session.connection.value)
        assertEquals(1, client.environmentCalls)
    }

    @Test
    fun refusedBindIsReportedAndARetryAsksAgain() = runTest {
        val session = newSession()
        session.attach()
        session.connect()
        runCurrent()
        link.refuseBind()
        runCurrent()
        assertTrue(session.connection.value is RootConnectionState.Unavailable)

        session.connect()
        runCurrent()
        assertEquals(2, link.bindCount)
    }

    @Test
    fun serviceThatDidNotBecomeRootIsUnavailable() = runTest {
        client.environment = client.environment.copy(isRootAvailable = false, uid = 10123)
        val session = connectedSession()

        val state = session.connection.value as RootConnectionState.Unavailable
        assertTrue(state.reason, "10123" in state.reason)
    }

    @Test
    fun failingInspectionIsUnavailableWithItsReason() = runTest {
        client.environmentFailure = IllegalStateException("inspection broke")
        val session = connectedSession()

        assertEquals(RootConnectionState.Unavailable("inspection broke"), session.connection.value)
    }

    @Test
    fun serviceLostDuringInspectionDoesNotCountAsConnected() = runTest {
        client.environmentGate = CompletableDeferred()
        val session = newSession()
        session.attach()
        session.connect()
        runCurrent()
        link.answerBind(client)
        runCurrent()

        link.loseService()
        client.environmentGate?.complete(Unit)
        runCurrent()

        assertTrue(session.connection.value is RootConnectionState.Unavailable)
    }

    @Test
    fun lastDetachWhileIdleUnbindsAndForgetsTheOutcome() = runTest {
        val session = connectedSession()
        session.startRun(audit)
        runCurrent()
        client.exchanges.single().answer.complete(IpcEnvelope(payload = FakeRootSession.sampleReport(dryRun = true)))
        runCurrent()
        assertTrue(session.run.value is RunState.Finished)
        assertEquals(0, link.unbindCount)

        session.detach()

        assertEquals(1, link.unbindCount)
        assertEquals(RootConnectionState.Checking, session.connection.value)
        assertEquals(RunState.Idle, session.run.value)
    }

    @Test
    fun givingTheServiceUpIsNotReportedAsALostConnection() = runTest {
        val session = connectedSession()
        val seen = mutableListOf<RootConnectionState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { session.connection.toList(seen) }

        session.detach()

        assertEquals(1, link.unbindCount)
        assertTrue(seen.toString(), seen.none { it is RootConnectionState.Unavailable })
        assertEquals(RootConnectionState.Checking, seen.last())
    }

    @Test
    fun lastDetachDuringARunKeepsTheServiceUntilTheRunEnds() = runTest {
        val report = FakeRootSession.sampleReport(dryRun = false)
        val session = connectedSession()
        session.startRun(grant)
        runCurrent()

        session.detach()
        assertEquals(0, link.unbindCount)
        assertTrue(session.run.value is RunState.Running)

        client.exchanges.single().answer.complete(IpcEnvelope(payload = report))
        runCurrent()
        assertEquals(1, link.unbindCount)
        assertEquals(RootConnectionState.Checking, session.connection.value)

        // The outcome waits for the next ViewModel and is put away once that one has left.
        session.attach()
        assertEquals(RunState.Finished(report), session.run.value)
        session.detach()
        assertEquals(RunState.Idle, session.run.value)
    }

    @Test
    fun runStartedBeforeTheServiceIsBoundWaitsForItAndTakesItsCancelAlong() = runTest {
        val session = newSession()
        session.attach()

        session.startRun(audit)
        val running = session.run.value as RunState.Running
        session.cancelRun()
        runCurrent()
        assertEquals(1, link.bindCount)
        assertTrue(client.exchanges.isEmpty())

        link.answerBind(client)
        runCurrent()

        assertEquals(running.runId, client.exchanges.single().runId)
        assertEquals(listOf(running.runId), client.cancelledRunIds)
    }

    @Test
    fun cancelReachesTheServiceOnceAndOnlyForTheActiveRun() = runTest {
        val session = connectedSession()
        session.cancelRun()
        session.startRun(audit)
        runCurrent()
        assertTrue(client.cancelledRunIds.isEmpty())

        session.cancelRun()
        session.cancelRun()
        runCurrent()
        val exchange = client.exchanges.single()
        assertEquals(listOf(exchange.runId), client.cancelledRunIds)

        exchange.answer.complete(
            IpcEnvelope(payload = FakeRootSession.sampleReport(dryRun = true, cancelled = true)),
        )
        runCurrent()
        session.cancelRun()
        session.startRun(audit)
        runCurrent()
        assertEquals(listOf(exchange.runId), client.cancelledRunIds)
    }

    @Test
    fun cancelThatCannotBeDeliveredDoesNotEndTheWaitForTheRun() = runTest {
        val report = FakeRootSession.sampleReport(dryRun = false)
        client.cancelFailure = IllegalStateException("service did not take the cancel")
        val session = connectedSession()
        session.startRun(grant)
        session.cancelRun()
        runCurrent()
        assertTrue(session.run.value is RunState.Running)

        client.exchanges.single().answer.complete(IpcEnvelope(payload = report))
        runCurrent()
        assertEquals(RunState.Finished(report), session.run.value)
    }

    @Test
    fun secondStartWhileARunIsActiveIsIgnored() = runTest {
        val session = connectedSession()
        session.startRun(audit)
        val first = session.run.value
        session.startRun(grant)
        runCurrent()

        assertEquals(first, session.run.value)
        assertEquals(1, client.exchanges.size)
    }

    @Test
    fun progressIsShownForTheActiveRunAndClearedWhenItEnds() = runTest {
        val progress = FakeRootSession.sampleProgress(processed = 3)
        val session = connectedSession()
        session.startRun(audit)
        runCurrent()
        val exchange = client.exchanges.single()

        exchange.onProgress(exchange.runId, progress)
        runCurrent()
        assertEquals(progress, session.progress.value)

        exchange.answer.complete(IpcEnvelope(payload = FakeRootSession.sampleReport(dryRun = true)))
        runCurrent()
        assertNull(session.progress.value)
    }

    @Test
    fun lostServiceFailsTheActiveRunAndItsLateAnswerIsIgnored() = runTest {
        val session = connectedSession()
        session.startRun(grant)
        runCurrent()

        link.loseService()

        val failed = session.run.value as RunState.Failed
        assertTrue(failed.rootLost)
        assertTrue(session.connection.value is RootConnectionState.Unavailable)

        client.exchanges.single().answer.complete(IpcEnvelope(payload = FakeRootSession.sampleReport(dryRun = false)))
        runCurrent()
        assertEquals(failed, session.run.value)
    }

    @Test
    fun progressAndAnswerOfAnEarlierRunDoNotTouchTheNextOne() = runTest {
        val progress = FakeRootSession.sampleProgress(processed = 7)
        val session = connectedSession()
        session.startRun(audit)
        runCurrent()
        val earlier = client.exchanges.single()
        link.loseService()

        val secondClient = FakeRootServiceClient()
        session.connect()
        runCurrent()
        link.answerBind(secondClient)
        runCurrent()
        session.startRun(grant)
        runCurrent()
        val running = session.run.value as RunState.Running
        assertTrue(running.runId != earlier.runId)

        earlier.onProgress(earlier.runId, progress)
        earlier.answer.complete(IpcEnvelope(payload = FakeRootSession.sampleReport(dryRun = true)))
        runCurrent()
        assertEquals(running, session.run.value)
        assertNull(session.progress.value)

        val current = secondClient.exchanges.single()
        current.onProgress(current.runId, progress)
        runCurrent()
        assertEquals(progress, session.progress.value)
    }

    @Test
    fun errorEnvelopeFailsTheRunWithoutBlamingRoot() = runTest {
        val session = connectedSession()
        session.startRun(grant)
        runCurrent()
        client.exchanges.single().answer.complete(IpcEnvelope(error = "IllegalStateException: appops is gone"))
        runCurrent()

        assertEquals(RunState.Failed("IllegalStateException: appops is gone", rootLost = false), session.run.value)
        assertTrue(session.connection.value is RootConnectionState.Connected)
    }

    @Test
    fun pipeThatEndsWithoutAnEnvelopeMeansTheRootProcessWasLost() = runTest {
        val session = connectedSession()
        session.startRun(grant)
        runCurrent()
        client.exchanges.single().answer.complete(null)
        runCurrent()

        assertTrue((session.run.value as RunState.Failed).rootLost)
    }

    @Test
    fun failingServiceCallFailsTheRunWithItsReason() = runTest {
        val session = connectedSession()
        session.startRun(grant)
        runCurrent()
        client.exchanges.single().answer.completeExceptionally(IllegalStateException("no descriptors left"))
        runCurrent()

        assertEquals(RunState.Failed("no descriptors left", rootLost = false), session.run.value)
    }

    @Test
    fun runFailsWithTheConnectionReasonWhenRootIsDenied() = runTest {
        link.rootGranted = false
        val session = newSession()
        session.attach()
        session.startRun(grant)
        runCurrent()

        val failed = session.run.value as RunState.Failed
        assertFalse(failed.rootLost)
        assertEquals(RootConnectionState.Unavailable(failed.message), session.connection.value)
        assertEquals(0, link.bindCount)
    }

    @Test
    fun runIsNotHandedToAServiceThatDidNotBecomeRoot() = runTest {
        client.environment = client.environment.copy(isRootAvailable = false, uid = 10123)
        val session = connectedSession()
        session.startRun(grant)
        runCurrent()

        assertFalse((session.run.value as RunState.Failed).rootLost)
        assertTrue(client.exchanges.isEmpty())
    }

    @Test
    fun installedPackagesComeFromTheBoundService() = runTest {
        val session = connectedSession()

        val expected = listOf(ExclusionAppCandidate("com.example.alpha", isSystemApp = false, userIds = listOf(0)))
        assertEquals(Result.success(expected), session.loadExclusionCandidates())
    }

    @Test
    fun installedPackagesCannotBeLoadedWithoutTheService() = runTest {
        val session = newSession()

        assertTrue(session.loadExclusionCandidates().isFailure)
    }

    @Test
    fun installedPackagesReportEveryWayTheAnswerCanGoWrong() = runTest {
        val session = connectedSession()

        client.candidatesAnswer = IpcEnvelope(error = "SecurityException: not allowed")
        assertEquals("SecurityException: not allowed", session.loadExclusionCandidates().exceptionOrNull()?.message)

        client.candidatesAnswer = null
        assertTrue(session.loadExclusionCandidates().isFailure)

        client.candidatesAnswer = IpcEnvelope()
        assertTrue(session.loadExclusionCandidates().isFailure)

        client.candidatesFailure = IllegalStateException("pipe could not be created")
        assertEquals("pipe could not be created", session.loadExclusionCandidates().exceptionOrNull()?.message)
        assertFalse(session.run.value is RunState.Running)
    }

    private fun TestScope.newSession(
        dispatcher: TestDispatcher = StandardTestDispatcher(testScheduler),
    ) = DefaultRootSession(link, mainDispatcher = dispatcher, bindTimeoutMs = BIND_TIMEOUT_MS)

    /** A session with one ViewModel attached and the service bound and inspected. */
    private fun TestScope.connectedSession(): DefaultRootSession {
        val session = newSession()
        session.attach()
        session.connect()
        runCurrent()
        link.answerBind(client)
        runCurrent()
        return session
    }

    private fun TestScope.advancePastBindTimeout() {
        runCurrent()
        advanceTimeBy(BIND_TIMEOUT_MS + 1)
        runCurrent()
    }

    private companion object {
        const val BIND_TIMEOUT_MS = 15_000L
    }
}
