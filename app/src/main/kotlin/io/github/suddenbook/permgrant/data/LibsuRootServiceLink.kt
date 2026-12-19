package io.github.suddenbook.permgrant.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.suddenbook.permgrant.ipc.IPermGrantRootService
import io.github.suddenbook.permgrant.root.service.PermGrantRootService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Binds PermGrantRootService through libsu and probes for a root shell. */
internal class LibsuRootServiceLink(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : RootServiceLink {
    private val intent = Intent(context.applicationContext, PermGrantRootService::class.java)
    private var listener: RootServiceLink.Listener? = null

    /**
     * The only connection object this process ever hands to libsu.
     *
     * libsu cannot take back a bind it has not answered yet, so retrying with a second object would leave two
     * bindings behind once the root process finally shows up. libsu calls back on the main thread.
     */
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val proxy = IPermGrantRootService.Stub.asInterface(service)
            listener?.onConnected(AidlRootServiceClient(proxy, ioDispatcher))
        }

        override fun onServiceDisconnected(name: ComponentName) {
            listener?.onDisconnected()
        }

        override fun onNullBinding(name: ComponentName) {
            listener?.onBindRefused()
        }
    }

    /** Getting a shell blocks until the root manager has answered, so the probe runs on the IO dispatcher. */
    override suspend fun hasRootAccess(): Boolean = withContext(ioDispatcher) {
        // libsu keeps handing out its cached shell. One that is not root or has died must go first, or access
        // that was granted in the meantime would never be noticed.
        val cached = Shell.getCachedShell()
        if (cached != null && (!cached.isRoot || !cached.isAlive)) closeQuietly(cached)
        val shell = try {
            Shell.getShell()
        } catch (error: RuntimeException) {
            null
        }
        when {
            shell == null -> false
            shell.isRoot -> true
            else -> {
                closeQuietly(shell)
                false
            }
        }
    }

    override fun bind(listener: RootServiceLink.Listener) {
        this.listener = listener
        RootService.bind(intent, connection)
    }

    override fun unbind() {
        RootService.unbind(connection)
    }

    private fun closeQuietly(shell: Shell) {
        try {
            shell.close()
        } catch (error: IOException) {
            // A shell that does not close cleanly is just as gone.
        }
    }
}
