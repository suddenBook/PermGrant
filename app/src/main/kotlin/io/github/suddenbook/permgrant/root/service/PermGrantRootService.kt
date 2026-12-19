package io.github.suddenbook.permgrant.root.service

import android.content.Intent
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.ipc.IPermGrantProgressCallback
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.root.engine.RootEngineGraph
import kotlinx.serialization.encodeToString
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privileged uid=0 RootService hosted by libsu that executes direct SystemServer Binder calls.
 */
class PermGrantRootService : RootService() {
    private val activeCancelled = AtomicBoolean(false)
    private val executionLock = Any()
    private val graph by lazy { RootEngineGraph(packageName) }

    /**
     * Lifts Android hidden-API restrictions immediately upon root service startup.
     */
    override fun onCreate() {
        super.onCreate()
        runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
    }

    /** Returns the AIDL Binder interface for the owning unprivileged UI process. */
    override fun onBind(intent: Intent): IBinder = binderStub

    private val binderStub = object : IPermGrantRootService.Stub() {
        override fun getEnvironmentInfoJson(): String =
            PermGrantJson.codec.encodeToString(graph.environmentInfo())

        override fun listExclusionCandidatesJson(): String =
            PermGrantJson.codec.encodeToString(graph.listExclusionCandidates())

        override fun executeRunJson(configJson: String, callback: IPermGrantProgressCallback?): String =
            synchronized(executionLock) {
                activeCancelled.set(false)
                val config = PermGrantJson.codec.decodeFromString<RunConfiguration>(configJson)
                val report = graph.execute(
                    config = config,
                    isCancelled = { activeCancelled.get() },
                    onProgress = { progress ->
                        callback?.let { listener ->
                            runCatching {
                                listener.onProgressJson(PermGrantJson.codec.encodeToString(progress))
                            }
                        }
                    },
                )
                PermGrantJson.codec.encodeToString(report)
            }

        override fun cancelActiveRun() {
            activeCancelled.set(true)
        }
    }
}
