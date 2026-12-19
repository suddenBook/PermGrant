package io.github.suddenbook.permgrant.data

import android.os.DeadObjectException
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.TransactionTooLargeException
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.fakes.FakeRootSession
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.ipc.IPermGrantRunListener
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Runs the AIDL client against an in-process service that answers the way the root service does: through the
 * pipe it is handed, before the call returns.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AidlRootServiceClientTest {
    private val service = InProcessService()
    private val report = FakeRootSession.sampleReport(dryRun = true)

    @Test
    fun environmentIsDecodedFromTheAnswerOfTheService() = runTest {
        val environment = FakeRootSession.sampleEnvironment()
        service.environmentJson = PermGrantJson.codec.encodeToString(environment)

        assertEquals(environment, client().environmentInfo())
    }

    @Test
    fun installedPackagesAreReadFromThePipe() = runTest {
        val candidates = listOf(ExclusionAppCandidate("com.example.alpha", isSystemApp = false, userIds = listOf(0)))
        service.candidatesAnswer = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = candidates))

        assertEquals(IpcEnvelope(payload = candidates), client().exclusionCandidates())
    }

    @Test
    fun runHandsOverItsIdAndConfigurationAndReturnsTheReportFromThePipe() = runTest {
        val config = RunConfiguration(scope = GrantScopeConfig(excludedPackages = setOf("com.example.bank")))
        service.runAnswer = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = report))

        val answer = client().run(runId = 7, config = config) { _, _ -> }

        assertEquals(IpcEnvelope(payload = report), answer)
        assertEquals(7, service.startedRunId)
        assertEquals(config, PermGrantJson.codec.decodeFromString<RunConfiguration>(service.startedConfigJson))
    }

    @Test
    fun errorWrittenByTheServiceComesBackAsAnError() = runTest {
        val failure = IpcEnvelope<BatchRunReport>(error = "engine failed")
        service.runAnswer = PermGrantJson.codec.encodeToString(failure)

        assertEquals(failure, client().run(1, RunConfiguration()) { _, _ -> })
    }

    @Test
    fun runTheServiceRefusesComesBackAsAnError() = runTest {
        service.acceptsRuns = false

        val answer = client().run(1, RunConfiguration()) { _, _ -> }

        assertNull(answer?.payload)
        assertEquals("The root service is still busy with another run.", answer?.error)
    }

    @Test
    fun answerThatEndsBeforeTheEnvelopeIsCompleteMeansTheRootProcessIsGone() = runTest {
        val complete = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = report))
        service.runAnswer = complete.take(complete.length / 2)
        service.candidatesAnswer = ""

        assertNull(client().run(1, RunConfiguration()) { _, _ -> })
        assertNull(client().exclusionCandidates())
    }

    @Test
    fun serviceThatCannotBeReachedMeansTheRootProcessIsGone() = runTest {
        service.failure = DeadObjectException()

        assertNull(client().run(1, RunConfiguration()) { _, _ -> })
        assertNull(client().exclusionCandidates())
    }

    @Test
    fun callThatFailsForAnotherReasonIsNotMistakenForALostRootProcess() = runTest {
        service.failure = TransactionTooLargeException("configuration too large")

        val thrown = try {
            client().run(1, RunConfiguration()) { _, _ -> }
            null
        } catch (error: TransactionTooLargeException) {
            error
        }

        assertEquals("configuration too large", thrown?.message)
    }

    @Test
    fun progressCallsAreRebuiltAndPassedOnWithTheirRunId() = runTest {
        val received = mutableListOf<Pair<Int, StageProgressUpdate>>()
        service.runAnswer = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = report))
        client().run(runId = 7, config = RunConfiguration()) { runId, update -> received += runId to update }

        val listener = checkNotNull(service.listener)
        listener.onProgress(7, 1, 3, StageId.APP_OPS.ordinal, 10, 4, 9)
        listener.onProgress(7, 1, 3, StageId.entries.size, 10, 5, 9)

        val expected = StageProgressUpdate(
            stageIndex = 1,
            totalStages = 3,
            stageId = StageId.APP_OPS,
            currentUserId = 10,
            processedPackages = 4,
            totalPackages = 9,
        )
        assertEquals(listOf(7 to expected), received)
    }

    @Test
    fun cancelIsPassedOnWithItsRunId() = runTest {
        client().cancelRun(7)

        assertEquals(listOf(7), service.cancelledRunIds)
    }

    private fun TestScope.client(): AidlRootServiceClient {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return AidlRootServiceClient(service, ioDispatcher = dispatcher, defaultDispatcher = dispatcher)
    }

    /** Implements the contract without a Binder in between, so it works on the very descriptor the client lends. */
    private class InProcessService : IPermGrantRootService {
        var environmentJson = ""
        var candidatesAnswer = ""
        var runAnswer = ""
        var acceptsRuns = true
        var failure: RemoteException? = null

        var startedRunId: Int? = null
        var startedConfigJson = ""
        var listener: IPermGrantRunListener? = null
        val cancelledRunIds = mutableListOf<Int>()

        override fun asBinder(): IBinder = throw UnsupportedOperationException("Not a remote object")

        override fun getEnvironmentInfoJson(): String = environmentJson

        override fun writeExclusionCandidates(sink: ParcelFileDescriptor) {
            failure?.let { throw it }
            write(sink, candidatesAnswer)
        }

        override fun startRun(
            runId: Int,
            configJson: String,
            reportSink: ParcelFileDescriptor,
            listener: IPermGrantRunListener,
        ): Boolean {
            failure?.let { throw it }
            if (!acceptsRuns) return false
            startedRunId = runId
            startedConfigJson = configJson
            this.listener = listener
            write(reportSink, runAnswer)
            return true
        }

        override fun cancelRun(runId: Int) {
            cancelledRunIds += runId
        }

        private fun write(sink: ParcelFileDescriptor, text: String) {
            ParcelFileDescriptor.AutoCloseOutputStream(sink).use { it.write(text.encodeToByteArray()) }
        }
    }
}
