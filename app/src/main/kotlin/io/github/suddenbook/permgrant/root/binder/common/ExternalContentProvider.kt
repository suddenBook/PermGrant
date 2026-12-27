package io.github.suddenbook.permgrant.root.binder.common

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Process
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver.requireMethod

/**
 * Talks to a content provider of another app from the root process. That process is no app the activity manager knows,
 * so a ContentResolver cannot serve it; the activity manager hands the provider out directly instead, the way it does
 * for the platform's own shell tools.
 *
 * The provider lives in an app process, which may die on its own. One such death is bridged by asking for the provider
 * again. A second one surfaces as an ordinary failure and never as a dead object, because the engine takes a dead
 * object for the end of SystemServer.
 */
class ExternalContentProvider(
    private val authority: String,
    private val userId: Int,
    private val activityManager: Any = BinderServiceLookup.requireService(
        serviceName = "activity",
        interfaceClassName = "android.app.IActivityManager",
    ),
) : AutoCloseable {
    private val token: IBinder = Binder()
    private var provider: Any? = null

    /** Whether the user has an app that publishes this provider. */
    fun isPublished(): Boolean = acquire() != null

    /**
     * Runs a provider-defined method and returns what it answers. A few providers take a method only from an app of
     * their vendor and compare no more than its name; for those [callerPackage] says on whose behalf root calls.
     */
    fun call(
        method: String,
        extras: Bundle?,
        arg: String? = null,
        callerPackage: String = ROOT_PACKAGE,
    ): Bundle? = withProvider { target ->
        val callMethod = requireMethod(
            target,
            "call",
            AttributionSource::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            Bundle::class.java,
        )
        ReflectionMethodResolver.invokeUnwrapped(
            callMethod,
            target,
            identityOf(callerPackage),
            authority,
            method,
            arg,
            extras,
        ) as Bundle?
    }

    /** Updates the rows behind the uri that meet the selection and returns how many the provider says it changed. */
    fun update(uri: Uri, values: ContentValues, selection: String? = null): Int = withProvider { target ->
        val updateMethod = requireMethod(
            target,
            "update",
            AttributionSource::class.java,
            Uri::class.java,
            ContentValues::class.java,
            Bundle::class.java,
        )
        ReflectionMethodResolver.invokeUnwrapped(
            updateMethod,
            target,
            identityOf(ROOT_PACKAGE),
            uri,
            values,
            argumentsFor(selection),
        ) as Int
    }

    /**
     * Reads every row behind the uri that meets the selection. Not every provider honours the columns asked for, so
     * [readRow] has to look them up by name.
     */
    fun <T> query(
        uri: Uri,
        columns: Array<String>? = null,
        selection: String? = null,
        readRow: (Cursor) -> T,
    ): List<T> = withProvider { target ->
        val queryMethod = requireMethod(
            target,
            "query",
            AttributionSource::class.java,
            Uri::class.java,
            Array<String>::class.java,
            Bundle::class.java,
            cancellationSignalClass(),
        )
        val cursor = ReflectionMethodResolver.invokeUnwrapped(
            queryMethod,
            target,
            identityOf(ROOT_PACKAGE),
            uri,
            columns,
            argumentsFor(selection),
            null,
        ) as Cursor? ?: error("Content provider '$authority' returned no cursor for $uri")
        cursor.use { rows ->
            buildList {
                while (rows.moveToNext()) add(readRow(rows))
            }
        }
    }

    /** Lets go of the provider, so that the app behind it is no longer held in memory. The next use asks again. */
    override fun close() {
        if (provider == null) return
        provider = null
        val release = ReflectionMethodResolver.findMethodOrNull(
            activityManager.javaClass,
            "removeContentProviderExternalAsUser",
            String::class.java,
            IBinder::class.java,
            Int::class.javaPrimitiveType!!,
        ) ?: return
        try {
            ReflectionMethodResolver.invokeUnwrapped(release, activityManager, authority, token, userId)
        } catch (_: Exception) {
            // Best effort: the platform releases the provider by itself once this process ends.
        }
    }

    private fun acquire(): Any? {
        provider?.let { return it }
        val getExternal = requireMethod(
            activityManager,
            "getContentProviderExternal",
            String::class.java,
            Int::class.javaPrimitiveType!!,
            IBinder::class.java,
            String::class.java,
        )
        val holder = ReflectionMethodResolver.invokeUnwrapped(
            getExternal,
            activityManager,
            authority,
            userId,
            token,
            CONNECTION_TAG,
        ) ?: return null
        return holder.javaClass.getField("provider").get(holder)?.also { provider = it }
    }

    private inline fun <T> withProvider(use: (target: Any) -> T): T {
        val first = acquire() ?: throw unavailable("is not available")
        try {
            return use(first)
        } catch (_: DeadObjectException) {
            provider = null
        }
        val second = acquire() ?: throw unavailable("did not come back after its app died")
        try {
            return use(second)
        } catch (_: DeadObjectException) {
            provider = null
            throw unavailable("died twice in a row")
        }
    }

    private fun identityOf(packageName: String): AttributionSource =
        AttributionSource.Builder(Process.myUid()).setPackageName(packageName).build()

    private fun argumentsFor(selection: String?): Bundle? =
        selection?.let { Bundle().apply { putString(ContentResolver.QUERY_ARG_SQL_SELECTION, it) } }

    private fun unavailable(what: String) = IllegalStateException("Content provider '$authority' of user $userId $what")

    @SuppressLint("PrivateApi")
    private fun cancellationSignalClass(): Class<*> = Class.forName("android.os.ICancellationSignal")

    private companion object {
        /** The name under which the platform knows a caller with uid 0. */
        const val ROOT_PACKAGE = "root"
        const val CONNECTION_TAG = "permgrant"
    }
}
