package io.github.suddenbook.permgrant.data

import android.os.DeadObjectException
import android.os.ParcelFileDescriptor
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.ipc.IPermGrantRunListener
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Talks to the root service over its AIDL proxy.
 *
 * Binder calls and pipe reads block, so they run on the IO dispatcher. Large answers are read from a pipe this
 * side creates and are decoded on the default dispatcher. A call that finds the service dead is reported like a
 * pipe that ended early; any other failure of a call is thrown to the caller.
 */
internal class AidlRootServiceClient(
    private val service: IPermGrantRootService,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : RootServiceClient {
    override suspend fun environmentInfo(): RootEnvironmentInfo = withContext(ioDispatcher) {
        PermGrantJson.codec.decodeFromString<RootEnvironmentInfo>(service.environmentInfoJson)
    }

    override suspend fun exclusionCandidates(): IpcEnvelope<List<ExclusionAppCandidate>>? {
        val answer = try {
            receive { sink ->
                service.writeExclusionCandidates(sink)
                true
            }
        } catch (error: DeadObjectException) {
            null
        }
        return answer?.let { decode(it) }
    }

    override suspend fun run(
        runId: Int,
        config: RunConfiguration,
        onProgress: (runId: Int, update: StageProgressUpdate) -> Unit,
    ): IpcEnvelope<BatchRunReport>? {
        val configJson = PermGrantJson.codec.encodeToString(config)
        val listener = ProgressListener(onProgress)
        val answer = try {
            receive { sink -> service.startRun(runId, configJson, sink, listener) }
        } catch (error: DeadObjectException) {
            return null
        }
        return if (answer == null) IpcEnvelope(error = RUN_REFUSED) else decode(answer)
    }

    override suspend fun cancelRun(runId: Int) {
        withContext(ioDispatcher) { service.cancelRun(runId) }
    }

    /**
     * Lends the service the write end of a fresh pipe and returns everything it wrote before closing it, or null
     * when [send] reports that the service did not take the pipe.
     */
    private suspend fun receive(send: (ParcelFileDescriptor) -> Boolean): String? = withContext(ioDispatcher) {
        val (source, sink) = ParcelFileDescriptor.createPipe()
        ParcelFileDescriptor.AutoCloseInputStream(source).use { input ->
            // The service works on its own duplicate of the write end. This copy must be closed right after the
            // call, or the read below would never see the end of the pipe.
            val taken = sink.use(send)
            if (taken) input.readBytes().decodeToString() else null
        }
    }

    private suspend inline fun <reified T> decode(answer: String): IpcEnvelope<T>? =
        withContext(defaultDispatcher) { decodePipeEnvelope<T>(answer) }

    /** Rebuilds progress updates from the plain values that cross the process boundary. */
    private class ProgressListener(
        private val forward: (runId: Int, update: StageProgressUpdate) -> Unit,
    ) : IPermGrantRunListener.Stub() {
        override fun onProgress(
            runId: Int,
            stageIndex: Int,
            totalStages: Int,
            stageOrdinal: Int,
            userId: Int,
            processed: Int,
            total: Int,
        ) {
            val stageId = StageId.entries.getOrNull(stageOrdinal) ?: return
            forward(
                runId,
                StageProgressUpdate(
                    stageIndex = stageIndex,
                    totalStages = totalStages,
                    stageId = stageId,
                    currentUserId = userId,
                    processedPackages = processed,
                    totalPackages = total,
                ),
            )
        }
    }

    private companion object {
        const val RUN_REFUSED = "The root service is still busy with another run."
    }
}
