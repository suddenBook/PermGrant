package io.github.suddenbook.permgrant.fakes

import android.content.AttributionSource
import android.content.ContentResolver
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import java.lang.reflect.Proxy

/**
 * The part of the platform that hands content providers to a process without a Context. It implements the framework's
 * own IActivityManager, so calls from the code under test have to match the real signatures.
 */
class FakeProviderHost(private val provide: (authority: String, userId: Int) -> FakeRemoteProvider?) {
    /** Every request for a provider and every release, in order. */
    val calls: MutableList<String> = ArrayList()

    /** The IActivityManager to pass to the code under test. */
    val activityManager: Any = implementFrameworkInterface("android.app.IActivityManager") { name, args ->
        when (name) {
            "getContentProviderExternal" -> {
                calls.add("get ${args[0]} ${args[1]}")
                provide(args[0] as String, args[1] as Int)?.let(::holderOf)
            }
            "removeContentProviderExternalAsUser" -> {
                calls.add("remove ${args[0]} ${args[2]}")
                null
            }
            else -> error("unexpected call of $name")
        }
    }

    private fun holderOf(provider: FakeRemoteProvider): Any {
        val holderClass = Class.forName("android.app.ContentProviderHolder")
        return holderClass.getConstructor(ProviderInfo::class.java).newInstance(ProviderInfo()).also { holder ->
            holderClass.getField("provider").set(holder, provider.binder)
        }
    }
}

/** A content provider in another process, seen through the framework's own IContentProvider. */
abstract class FakeRemoteProvider {
    /** Package names the callers identified themselves with. */
    val callers: MutableList<String?> = ArrayList()

    /** The IContentProvider the platform hands out for this provider. */
    val binder: Any = implementFrameworkInterface("android.content.IContentProvider") { name, args ->
        callers.add((args[0] as AttributionSource).packageName)
        when (name) {
            "call" -> onCall(args[1] as String, args[2] as String, args[3] as String?, args[4] as Bundle?)
            "update" -> onUpdate(args[1] as Uri, args[2] as ContentValues, selectionIn(args[3]))
            "query" -> onQuery(args[1] as Uri, (args[2] as Array<*>?)?.map { it as String }, selectionIn(args[3]))
            else -> error("unexpected call of $name")
        }
    }

    /** Answers IContentProvider.call; without an override, by the shorter form for methods that take no argument. */
    open fun onCall(authority: String, method: String, arg: String?, extras: Bundle?): Bundle? =
        onCall(authority, method, extras ?: Bundle.EMPTY)

    /** Answers IContentProvider.call for a method that takes no argument. */
    open fun onCall(authority: String, method: String, extras: Bundle): Bundle? = error("no method $method")

    /** Answers IContentProvider.update with the number of changed rows. */
    open fun onUpdate(uri: Uri, values: ContentValues, selection: String?): Int = onUpdate(uri, values)

    /** Answers IContentProvider.update for a provider that is asked without a selection. */
    open fun onUpdate(uri: Uri, values: ContentValues): Int = 0

    /** Answers IContentProvider.query; no columns stand for all of them. */
    open fun onQuery(uri: Uri, columns: List<String>?, selection: String?): Cursor? = onQuery(uri, columns.orEmpty())

    /** Answers IContentProvider.query for a provider that is asked without a selection. */
    open fun onQuery(uri: Uri, columns: List<String>): Cursor? = null

    private fun selectionIn(arguments: Any?): String? =
        (arguments as Bundle?)?.getString(ContentResolver.QUERY_ARG_SQL_SELECTION)
}

private fun implementFrameworkInterface(name: String, answer: (name: String, args: Array<Any?>) -> Any?): Any {
    val type = Class.forName(name)
    return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
        answer(method.name, args ?: emptyArray())
    }
}
