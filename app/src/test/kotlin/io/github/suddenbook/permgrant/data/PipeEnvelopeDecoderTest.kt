package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.fakes.FakeRootSession
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.IpcEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Checks that an answer read from a pipe counts only when the whole envelope has arrived. */
class PipeEnvelopeDecoderTest {
    @Test
    fun completeEnvelopesDecodeToTheirPayloadOrError() {
        val report = FakeRootSession.sampleReport(dryRun = false)
        val candidates = listOf(
            ExclusionAppCandidate("com.example.alpha", isSystemApp = true, userIds = listOf(0, 10)),
        )

        val reportAnswer = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = report))
        val listAnswer = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = candidates))
        val errorAnswer = PermGrantJson.codec.encodeToString(IpcEnvelope<BatchRunReport>(error = "run failed"))

        assertEquals(IpcEnvelope(payload = report), decodePipeEnvelope<BatchRunReport>(reportAnswer))
        assertEquals(IpcEnvelope(payload = candidates), decodePipeEnvelope<List<ExclusionAppCandidate>>(listAnswer))
        assertEquals(IpcEnvelope<BatchRunReport>(error = "run failed"), decodePipeEnvelope<BatchRunReport>(errorAnswer))
    }

    @Test
    fun answerCutOffAnywhereBeforeItsEndIsNotAnEnvelope() {
        val report = FakeRootSession.sampleReport(dryRun = true)
        val answer = PermGrantJson.codec.encodeToString(IpcEnvelope(payload = report))

        for (length in 0 until answer.length) {
            val cutOff = answer.take(length)
            assertNull("Accepted the first $length characters", decodePipeEnvelope<BatchRunReport>(cutOff))
        }
    }
}
