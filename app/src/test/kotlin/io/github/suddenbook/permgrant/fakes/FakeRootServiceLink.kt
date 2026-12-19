package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.data.RootServiceClient
import io.github.suddenbook.permgrant.data.RootServiceLink

/**
 * Stands in for libsu in session tests. A bind stays unanswered until the test answers it, the way a root process
 * that is slow to start would leave it, and giving the binding up is echoed as a disconnect like libsu does.
 */
internal class FakeRootServiceLink : RootServiceLink {
    private var listener: RootServiceLink.Listener? = null

    var rootGranted = true
    var probeCount = 0
    var bindCount = 0
    var unbindCount = 0

    /** When set, a bind is answered from inside the call, as libsu does for a service it already holds. */
    var clientForImmediateAnswer: RootServiceClient? = null

    override suspend fun hasRootAccess(): Boolean {
        probeCount++
        return rootGranted
    }

    override fun bind(listener: RootServiceLink.Listener) {
        bindCount++
        this.listener = listener
        clientForImmediateAnswer?.let { listener.onConnected(it) }
    }

    override fun unbind() {
        unbindCount++
        listener?.onDisconnected()
    }

    fun answerBind(client: RootServiceClient) {
        checkNotNull(listener) { "No bind was requested" }.onConnected(client)
    }

    fun refuseBind() {
        checkNotNull(listener) { "No bind was requested" }.onBindRefused()
    }

    /** The root process died or the service stopped on its own. */
    fun loseService() {
        checkNotNull(listener) { "No bind was requested" }.onDisconnected()
    }
}
