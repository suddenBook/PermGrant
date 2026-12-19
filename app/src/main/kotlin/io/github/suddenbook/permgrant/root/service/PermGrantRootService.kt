package io.github.suddenbook.permgrant.root.service

import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import com.topjohnwu.superuser.ipc.RootService
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.ipc.IPermGrantRunListener
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.root.engine.RootEngineGraph
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privileged uid=0 service hosted by libsu: a thin adapter that puts the root engine behind the AIDL contract.
 *
 * Binder threads only take requests. Runs and package listings execute on the service's own threads and answer
 * through the caller's pipe, so no answer is limited by the size of a Binder transaction.
 */
class PermGrantRootService : RootService() {
    private val graph by lazy { RootEngineGraph(packageName) }

    /** The app's appId. Only this part of a uid is compared, because the caller may run as another user. */
    private val ownAppId by lazy { UidClassifier.extractAppId(applicationInfo.uid) }

    // Neither executor is ever shut down: libsu ends the whole process as soon as the service is unbound.
    private val runExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "permgrant-run") }
    private val transferExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "permgrant-transfer") }

    private val runActive = AtomicBoolean(false)

    /** Runs that were asked to stop. An id may arrive before its run does and is forgotten when that run ends. */
    private val cancelledRunIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    private val binder = object : IPermGrantRootService.Stub() {
        /** Lets only the app that owns this service through, whatever the transaction is. */
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            val callerUid = Binder.getCallingUid()
            if (UidClassifier.extractAppId(callerUid) != ownAppId) {
                throw SecurityException("uid $callerUid does not own the PermGrant root service")
            }
            return super.onTransact(code, data, reply, flags)
        }

        override fun getEnvironmentInfoJson(): String =
            try {
                PermGrantJson.codec.encodeToString(graph.environmentInfo())
            } catch (error: Exception) {
                // Binder carries only a few exception types back to the caller; this is one of them.
                throw IllegalStateException(describe(error))
            }

        override fun writeExclusionCandidates(sink: ParcelFileDescriptor) {
            transferExecutor.execute {
                answer(sink) { graph.listExclusionCandidates() }
            }
        }

        override fun startRun(
            runId: Int,
            configJson: String,
            reportSink: ParcelFileDescriptor,
            listener: IPermGrantRunListener?,
        ): Boolean {
            if (!runActive.compareAndSet(false, true)) {
                closeUnused(reportSink)
                return false
            }
            runExecutor.execute {
                answer(
                    sink = reportSink,
                    beforeClose = {
                        cancelledRunIds.remove(runId)
                        runActive.set(false)
                    },
                ) { execute(runId, configJson, listener) }
            }
            return true
        }

        override fun cancelRun(runId: Int) {
            cancelledRunIds.add(runId)
        }
    }

    /** Lifts the hidden-API restrictions the engine's reflection depends on. */
    override fun onCreate() {
        super.onCreate()
        try {
            HiddenApiBypass.addHiddenApiExemptions("")
        } catch (error: RuntimeException) {
            // Without the exemption the service still starts; the engine reports each call that fails.
        } catch (error: LinkageError) {
            // Same as above, for a bypass that cannot even initialize on this runtime.
        }
    }

    /** Returns the AIDL Binder interface for the owning unprivileged UI process. */
    override fun onBind(intent: Intent): IBinder = binder

    private fun execute(runId: Int, configJson: String, listener: IPermGrantRunListener?): BatchRunReport =
        graph.execute(
            config = PermGrantJson.codec.decodeFromString<RunConfiguration>(configJson),
            isCancelled = { runId in cancelledRunIds },
            onProgress = { progress -> report(listener, runId, progress) },
        )

    /** Passes progress on. The run does not depend on anyone listening, so a call that fails is ignored. */
    private fun report(listener: IPermGrantRunListener?, runId: Int, progress: StageProgressUpdate) {
        if (listener == null) return
        try {
            listener.onProgress(
                runId,
                progress.stageIndex,
                progress.totalStages,
                progress.stageId.ordinal,
                progress.currentUserId,
                progress.processedPackages,
                progress.totalPackages,
            )
        } catch (error: Exception) {
            // The listener's process is unreachable or misbehaving; the run goes on without it.
        }
    }

    /**
     * Answers through the pipe: writes one envelope holding what [produce] returns, or why it failed, then closes
     * the sink. The reader takes the end of the pipe as the end of the answer, so [beforeClose] runs after the
     * bytes are out and before that end becomes visible.
     */
    private inline fun <reified T> answer(
        sink: ParcelFileDescriptor,
        beforeClose: () -> Unit = {},
        produce: () -> T,
    ) {
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(sink).use { output ->
                try {
                    val envelope = try {
                        PermGrantJson.codec.encodeToString(IpcEnvelope(payload = produce()))
                    } catch (error: Exception) {
                        PermGrantJson.codec.encodeToString(IpcEnvelope<T>(error = describe(error)))
                    }
                    output.write(envelope.encodeToByteArray())
                } finally {
                    beforeClose()
                }
            }
        } catch (error: IOException) {
            // The reading side is gone, so nobody is left to answer.
        }
    }

    private fun describe(error: Exception): String = "${error.javaClass.simpleName}: ${error.message}"

    private fun closeUnused(sink: ParcelFileDescriptor) {
        try {
            sink.close()
        } catch (error: IOException) {
            // Nothing was written, so a descriptor that fails to close costs nothing.
        }
    }
}
