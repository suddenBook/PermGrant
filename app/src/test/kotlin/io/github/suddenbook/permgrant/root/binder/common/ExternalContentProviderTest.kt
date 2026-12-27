package io.github.suddenbook.permgrant.root.binder.common

import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.DeadObjectException
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the route from the root process to another app's content provider, above all what happens when the app
 * behind the provider dies, which must never look like the end of SystemServer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExternalContentProviderTest {
    @Test
    fun callsUpdatesAndQueriesThroughTheProviderTheActivityManagerHandsOut() {
        val remote = EchoProvider()
        val host = FakeProviderHost { _, _ -> remote }
        val provider = ExternalContentProvider(AUTHORITY, userId = 10, host.activityManager)

        val answer = provider.call("ping", Bundle().apply { putInt("number", 7) })
        val changed = provider.update(ROWS, ContentValues().apply { put("name", "a") })
        val rows = provider.query(ROWS, arrayOf("name")) { it.getString(0) }

        assertEquals(7, answer?.getInt("number"))
        assertEquals(1, changed)
        assertEquals(listOf("first", "second"), rows)
        assertEquals(listOf("call $AUTHORITY ping", "update $ROWS name=a", "query $ROWS [name]"), remote.calls)
        assertEquals(setOf("root"), remote.callers.toSet())
        // The provider is asked for once, for the right user, and then kept.
        assertEquals(listOf("get $AUTHORITY 10"), host.calls)
    }

    @Test
    fun saysThatAProviderIsMissingInsteadOfFailing() {
        val provider = ExternalContentProvider(AUTHORITY, 0, FakeProviderHost { _, _ -> null }.activityManager)

        assertFalse(provider.isPublished())
        val error = assertThrows(IllegalStateException::class.java) { provider.call("ping", Bundle()) }
        assertEquals("Content provider '$AUTHORITY' of user 0 is not available", error.message)
    }

    @Test
    fun treatsAQueryWithoutACursorAsAFailureAndNotAsNoRows() {
        val withoutCursor = object : FakeRemoteProvider() {}
        val host = FakeProviderHost { _, _ -> withoutCursor }
        val provider = ExternalContentProvider(AUTHORITY, 0, host.activityManager)

        assertThrows(IllegalStateException::class.java) { provider.query(ROWS, arrayOf("name")) { it.getString(0) } }
    }

    @Test
    fun asksForTheProviderAgainWhenItsAppHasDied() {
        val restarted = EchoProvider()
        val instances = ArrayDeque(listOf(EchoProvider(isDead = true), restarted))
        val host = FakeProviderHost { _, _ -> instances.removeFirst() }
        val provider = ExternalContentProvider(AUTHORITY, 0, host.activityManager)

        assertEquals(1, provider.update(ROWS, ContentValues()))

        assertEquals(1, restarted.calls.size)
        assertEquals(2, host.calls.size)
    }

    @Test
    fun reportsAnAppThatKeepsDyingWithoutLeavingADeadObjectInTheCauses() {
        val host = FakeProviderHost { _, _ -> EchoProvider(isDead = true) }
        val provider = ExternalContentProvider(AUTHORITY, 0, host.activityManager)

        val error = assertThrows(IllegalStateException::class.java) { provider.call("ping", Bundle()) }

        assertEquals("Content provider '$AUTHORITY' of user 0 died twice in a row", error.message)
        assertTrue(generateSequence<Throwable>(error) { it.cause }.none { it is DeadObjectException })
    }

    @Test
    fun letsTheDeathOfSystemServerThrough() {
        val host = FakeProviderHost { _, _ -> throw DeadObjectException() }
        val provider = ExternalContentProvider(AUTHORITY, 0, host.activityManager)

        assertThrows(DeadObjectException::class.java) { provider.call("ping", Bundle()) }
    }

    @Test
    fun handsTheProviderBackOnceAndCanBeUsedAgainAfterwards() {
        val host = FakeProviderHost { _, _ -> EchoProvider() }
        val provider = ExternalContentProvider(AUTHORITY, 0, host.activityManager)
        provider.close()
        assertEquals(emptyList<String>(), host.calls)

        provider.call("ping", Bundle())
        provider.close()
        provider.close()
        provider.call("ping", Bundle())

        assertEquals(listOf("get $AUTHORITY 0", "remove $AUTHORITY 0", "get $AUTHORITY 0"), host.calls)
    }

    /** Answers a call with its own extras, or fails every call the way a dead process does. */
    private class EchoProvider(private val isDead: Boolean = false) : FakeRemoteProvider() {
        val calls = ArrayList<String>()

        override fun onCall(authority: String, method: String, extras: Bundle): Bundle {
            log("call $authority $method")
            return extras
        }

        override fun onUpdate(uri: Uri, values: ContentValues): Int {
            log("update $uri $values")
            return 1
        }

        override fun onQuery(uri: Uri, columns: List<String>): Cursor {
            log("query $uri $columns")
            return MatrixCursor(columns.toTypedArray()).apply {
                addRow(arrayOf("first"))
                addRow(arrayOf("second"))
            }
        }

        private fun log(call: String) {
            if (isDead) throw DeadObjectException()
            calls.add(call)
        }
    }

    private companion object {
        const val AUTHORITY = "com.example.provider"
        val ROWS: Uri = Uri.parse("content://com.example.provider/rows")
    }
}
