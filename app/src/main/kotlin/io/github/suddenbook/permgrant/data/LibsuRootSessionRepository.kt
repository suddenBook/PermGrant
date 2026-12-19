package io.github.suddenbook.permgrant.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.ipc.IPermGrantProgressCallback
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.root.service.PermGrantRootService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString

/**
 * Production libsu RootService client executing all blocking shell and AIDL calls off the main thread.
 */
class LibsuRootSessionRepository(
    context: Context,
) : RootSessionRepository {
    private val appContext: Context = context.applicationContext
    private val connectionMutex = Mutex()

    @Volatile
    private var activeService: IPermGrantRootService? = null

    @Volatile
    private var activeConnection: ServiceConnection? = null

    /**
     * Verifies superuser access, binds PermGrantRootService, and fetches environment metadata.
     *
     * @return Result holding RootEnvironmentInfo or root-denial failure (shape: scalar Result<RootEnvironmentInfo>, units: environment info).
     */
    override suspend fun connectAndInspect(): Result<RootEnvironmentInfo> = runCatching {
        val service = ensureBoundService()
        val json = withContext(Dispatchers.IO) { service.environmentInfoJson }
        PermGrantJson.codec.decodeFromString<RootEnvironmentInfo>(json)
    }.onFailure(::invalidateIfBinderDied)

    /**
     * Queries deduplicated package candidates across all active users via AIDL on Dispatchers.IO.
     *
     * @return Result containing exclusion candidates (shape: scalar Result<List<ExclusionAppCandidate>>, units: app candidates).
     */
    override suspend fun listExclusionCandidates(): Result<List<ExclusionAppCandidate>> = runCatching {
        val service = ensureBoundService()
        val json = withContext(Dispatchers.IO) { service.listExclusionCandidatesJson() }
        PermGrantJson.codec.decodeFromString<List<ExclusionAppCandidate>>(json)
    }.onFailure(::invalidateIfBinderDied)

    /**
     * Runs an audit or permission grant pass over AIDL with one-way streaming progress updates.
     *
     * @param config Scope, stage switches, and dry-run mode (shape: scalar RunConfiguration, units: configuration record).
     * @param onProgress Streaming progress consumer (shape: function (StageProgressUpdate) -> Unit, units: progress event).
     * @return Result holding the completed BatchRunReport (shape: scalar Result<BatchRunReport>, units: report record).
     */
    override suspend fun executeRun(
        config: RunConfiguration,
        onProgress: (StageProgressUpdate) -> Unit,
    ): Result<BatchRunReport> = runCatching {
        val service = ensureBoundService()
        val configJson = PermGrantJson.codec.encodeToString(config)
        val callback = object : IPermGrantProgressCallback.Stub() {
            override fun onProgressJson(progressJson: String?) {
                if (progressJson.isNullOrBlank()) return
                runCatching {
                    val progress = PermGrantJson.codec.decodeFromString<StageProgressUpdate>(progressJson)
                    onProgress(progress)
                }
            }
        }
        val reportJson = withContext(Dispatchers.IO) {
            service.executeRunJson(configJson, callback)
        }
        PermGrantJson.codec.decodeFromString<BatchRunReport>(reportJson)
    }.onFailure(::invalidateIfBinderDied)

    /**
     * Signals the root service to stop the active audit or grant run cooperatively.
     */
    override suspend fun cancelActiveRun() {
        val service = activeService ?: return
        withContext(Dispatchers.IO) {
            runCatching { service.cancelActiveRun() }
        }
    }

    /**
     * Unbinds the active libsu RootService connection on the main thread safely.
     */
    override suspend fun disconnect() {
        connectionMutex.withLock {
            val conn = activeConnection
            activeService = null
            activeConnection = null
            if (conn != null) {
                withContext(Dispatchers.Main.immediate) {
                    runCatching { RootService.unbind(conn) }
                }
            }
        }
    }

    /**
     * Returns an existing live AIDL proxy or binds a fresh PermGrantRootService session.
     *
     * @return Live IPermGrantRootService proxy (shape: scalar IPermGrantRootService, units: AIDL proxy).
     */
    private suspend fun ensureBoundService(): IPermGrantRootService = connectionMutex.withLock {
        val existing = activeService
        if (existing != null && existing.asBinder().isBinderAlive) {
            return@withLock existing
        }

        val staleConn = activeConnection
        activeService = null
        activeConnection = null
        if (staleConn != null) {
            withContext(Dispatchers.Main.immediate) {
                runCatching { RootService.unbind(staleConn) }
            }
        }

        val hasRoot = withContext(Dispatchers.IO) {
            // Close any previously cached non-root or dead shell so Retry picks up newly granted su access.
            val cached = Shell.getCachedShell()
            if (cached != null && (!cached.isRoot || !cached.isAlive)) {
                runCatching { cached.close() }
            }
            val shell = runCatching { Shell.getShell() }.getOrNull()
            val granted = shell?.isRoot == true
            if (!granted && shell != null) {
                runCatching { shell.close() }
            }
            granted
        }
        check(hasRoot) {
            "Root access unavailable. Grant superuser permission to PermGrant in Magisk, KernelSU, or APatch."
        }

        val boundDeferred = CompletableDeferred<IPermGrantRootService>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val proxy = IPermGrantRootService.Stub.asInterface(service)
                if (proxy != null) {
                    activeService = proxy
                    boundDeferred.complete(proxy)
                } else {
                    boundDeferred.completeExceptionally(
                        IllegalStateException("RootService returned a null Binder interface"),
                    )
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                activeService = null
            }

            override fun onBindingDied(name: ComponentName?) {
                activeService = null
                if (!boundDeferred.isCompleted) {
                    boundDeferred.completeExceptionally(
                        IllegalStateException("RootService process died during binding"),
                    )
                }
            }
        }

        val intent = Intent(appContext, PermGrantRootService::class.java)
        withContext(Dispatchers.Main.immediate) {
            RootService.bind(intent, connection)
        }

        val proxy = try {
            withTimeout(BIND_TIMEOUT_MS) { boundDeferred.await() }
        } catch (err: Throwable) {
            withContext(Dispatchers.Main.immediate) {
                runCatching { RootService.unbind(connection) }
            }
            throw err
        }
        activeConnection = connection
        proxy
    }

    private fun invalidateIfBinderDied(error: Throwable) {
        if (error is DeadObjectException || error.cause is DeadObjectException) {
            activeService = null
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS: Long = 15_000L
    }
}
