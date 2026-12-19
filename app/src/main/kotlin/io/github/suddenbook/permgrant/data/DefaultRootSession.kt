package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.IpcEnvelope
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The session every ViewModel shares, living as long as the process.
 *
 * All of its state is touched on the main thread only: public calls arrive there, libsu calls back there, and
 * work that has to leave the thread comes back before it reads or writes anything here. Because each suspension
 * lets other events in, the code after one checks the state again instead of trusting what it saw before.
 */
internal class DefaultRootSession(
    private val link: RootServiceLink,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val bindTimeoutMs: Long = BIND_TIMEOUT_MS,
) : RootSession, RootServiceLink.Listener {
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val ledger = RunLedger()
    private val _connection = MutableStateFlow<RootConnectionState>(RootConnectionState.Checking)

    private var attachCount = 0
    private var client: RootServiceClient? = null

    /** Present from the moment a bind is requested until libsu answers it, however long that takes. */
    private var pendingBind: CompletableDeferred<Unit>? = null
    private var connectJob: Job? = null

    /** The service is worth holding on to while a ViewModel is attached or a run has not ended. */
    private val isNeeded: Boolean
        get() = attachCount > 0 || ledger.isRunActive

    override val connection: StateFlow<RootConnectionState> = _connection.asStateFlow()

    override val run: StateFlow<RunState>
        get() = ledger.run

    override val progress: StateFlow<StageProgressUpdate?>
        get() = ledger.progress

    override fun attach() {
        attachCount++
    }

    override fun detach() {
        if (attachCount == 0) return
        attachCount--
        if (isNeeded) return
        // The ViewModel that is leaving has seen the outcome of the last run, so the next one starts clean.
        ledger.clear()
        release()
    }

    override fun connect() {
        if (connectJob?.isActive == true || !isNeeded) return
        if (client != null && _connection.value is RootConnectionState.Connected) return
        // Started only after it is stored: libsu may answer a bind from inside the call, and that answer looks at
        // this job to tell whether an attempt is already taking care of the new connection.
        val attempt = scope.launch(start = CoroutineStart.LAZY) {
            _connection.value = RootConnectionState.Checking
            _connection.value = establish()
        }
        connectJob = attempt
        attempt.start()
    }

    override fun startRun(config: RunConfiguration) {
        val runId = ledger.begin(config.dryRun) ?: return
        scope.launch {
            carryOut(runId, config)
            if (!isNeeded) release()
        }
    }

    override fun cancelRun() {
        ledger.requestCancel()
    }

    override suspend fun loadExclusionCandidates(): Result<List<ExclusionAppCandidate>> =
        withContext(mainDispatcher) {
            val bound = client ?: return@withContext Result.failure(IllegalStateException(NOT_CONNECTED))
            try {
                val answer = bound.exclusionCandidates()
                val candidates = answer?.payload
                when {
                    answer == null -> Result.failure(IllegalStateException(ROOT_PROCESS_GONE))
                    candidates != null -> Result.success(candidates)
                    else -> Result.failure(IllegalStateException(answer.error ?: EMPTY_ANSWER))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    override fun onConnected(client: RootServiceClient) {
        val attemptIsWaiting = connectJob?.isActive == true
        this.client = client
        answerPendingBind()
        when {
            // Everyone left while libsu was still starting the root process.
            !isNeeded -> release()
            // The attempt that asked for this bind gave up waiting, so nobody else will inspect the service.
            !attemptIsWaiting -> connect()
        }
    }

    override fun onBindRefused() {
        answerPendingBind()
    }

    override fun onDisconnected() {
        // Giving the binding up is echoed here as well; by then the client has already been dropped.
        if (client == null) return
        client = null
        _connection.value = RootConnectionState.Unavailable(DISCONNECTED)
        ledger.failActive(ROOT_PROCESS_GONE, rootLost = true)
        if (!isNeeded) release()
    }

    /** Brings the connection up and describes the result; never throws for a failure it can describe. */
    private suspend fun establish(): RootConnectionState {
        if (client == null) {
            awaitBinding()?.let { reason -> return RootConnectionState.Unavailable(reason) }
        }
        val bound = client ?: return RootConnectionState.Unavailable(DISCONNECTED)
        val info = try {
            bound.environmentInfo()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return RootConnectionState.Unavailable(error.message ?: NO_ANSWER)
        }
        return when {
            client !== bound -> RootConnectionState.Unavailable(DISCONNECTED)
            !info.isRootAvailable ->
                RootConnectionState.Unavailable("Root process did not elevate to uid 0 (got uid ${info.uid}).")
            else -> RootConnectionState.Connected(info)
        }
    }

    /**
     * Waits for the service binding and returns why it did not come, or null when it is there.
     *
     * A bind is requested only if none is pending. libsu cannot withdraw a request it has not answered, so after
     * a timeout the same request is waited for again instead of adding a second one.
     */
    private suspend fun awaitBinding(): String? {
        var pending = pendingBind
        if (pending == null) {
            if (!link.hasRootAccess()) return ROOT_DENIED
            pending = CompletableDeferred()
            pendingBind = pending
            link.bind(this)
        }
        // A plain withTimeout would turn a slow root process into a cancellation of this attempt.
        val answered = withTimeoutOrNull(bindTimeoutMs) { pending.await() } != null
        return when {
            client != null -> null
            answered -> BIND_REFUSED
            else -> BIND_TIMED_OUT
        }
    }

    private fun answerPendingBind() {
        val pending = pendingBind
        pendingBind = null
        pending?.complete(Unit)
    }

    /** Sees one run through, from getting hold of the service to recording how the run ended. */
    private suspend fun carryOut(runId: Int, config: RunConfiguration) {
        val bound = awaitUsableClient()
        if (bound == null) {
            // Nothing was handed over, so the failure is the missing connection, not a root process that got lost.
            ledger.fail(runId, unavailableReason(), rootLost = false)
            return
        }
        val answer = try {
            exchange(bound, runId, config)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            ledger.fail(runId, error.message ?: RUN_FAILED, rootLost = false)
            return
        }
        val report = answer?.payload
        when {
            answer == null -> ledger.fail(runId, ROOT_PROCESS_GONE, rootLost = true)
            report != null -> ledger.finish(runId, report)
            else -> ledger.fail(runId, answer.error ?: RUN_FAILED, rootLost = false)
        }
    }

    /** Returns the service once it is bound and inspected, connecting first when it is not; null if that fails. */
    private suspend fun awaitUsableClient(): RootServiceClient? {
        if (_connection.value !is RootConnectionState.Connected) {
            connect()
            connectJob?.join()
        }
        return client.takeIf { _connection.value is RootConnectionState.Connected }
    }

    /**
     * Hands the run to the service and waits for its answer. A cancel request is passed on as soon as it exists,
     * whether the user asked before or after the run reached the service.
     */
    private suspend fun exchange(
        bound: RootServiceClient,
        runId: Int,
        config: RunConfiguration,
    ): IpcEnvelope<BatchRunReport>? = coroutineScope {
        val cancelForwarder = launch {
            ledger.cancelRequest.first { it == runId }
            try {
                bound.cancelRun(runId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A cancel that cannot be delivered must not end the wait: the run still reports how it ended.
            }
        }
        try {
            bound.run(runId, config, ::postProgress)
        } finally {
            cancelForwarder.cancel()
        }
    }

    /** Called on Binder threads; the ledger decides on the main thread whether the update still matters. */
    private fun postProgress(runId: Int, update: StageProgressUpdate) {
        scope.launch { ledger.onProgress(runId, update) }
    }

    /** Lets the root service go, which makes libsu end the root process, and returns to the initial state. */
    private fun release() {
        connectJob?.cancel()
        connectJob = null
        if (client != null) {
            client = null
            link.unbind()
        }
        _connection.value = RootConnectionState.Checking
    }

    private fun unavailableReason(): String =
        (_connection.value as? RootConnectionState.Unavailable)?.reason ?: NOT_CONNECTED

    private companion object {
        const val BIND_TIMEOUT_MS = 15_000L
        const val ROOT_DENIED =
            "Root access unavailable. Grant superuser permission to PermGrant in Magisk, KernelSU, or APatch."
        const val BIND_TIMED_OUT = "The root service did not start in time."
        const val BIND_REFUSED = "The root process did not hand out the service."
        const val DISCONNECTED = "The root service disconnected."
        const val NOT_CONNECTED = "The root service is not connected."
        const val NO_ANSWER = "The root service did not answer."
        const val ROOT_PROCESS_GONE = "The root process stopped before it had answered."
        const val EMPTY_ANSWER = "The root service sent an empty answer."
        const val RUN_FAILED = "The run failed."
    }
}
