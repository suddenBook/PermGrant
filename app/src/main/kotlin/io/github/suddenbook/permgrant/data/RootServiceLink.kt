package io.github.suddenbook.permgrant.data

/** What the session needs from libsu, kept behind an interface so the session's own logic runs without a device. */
internal interface RootServiceLink {
    /** Asks for a root shell and tells whether superuser access was granted. */
    suspend fun hasRootAccess(): Boolean

    /**
     * Requests the service binding. The answer goes to [listener], possibly long after the caller stopped waiting
     * for it, and a request that is still unanswered cannot be taken back. Main thread only.
     */
    fun bind(listener: Listener)

    /** Gives the binding up so the root process can end. Main thread only. */
    fun unbind()

    /** Answer to a bind request and later fate of the binding; always called on the main thread. */
    interface Listener {
        fun onConnected(client: RootServiceClient)

        /** The service is gone, by itself or as the echo of [unbind]. */
        fun onDisconnected()

        /** The root process is there but did not hand out the service. */
        fun onBindRefused()
    }
}
