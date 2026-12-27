package io.github.suddenbook.permgrant.root.binder

import android.os.Bundle
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies the notice to the media provider, which takes it only in the exact form the permission manager sends. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaProviderAccessGatewayTest {
    @Test
    fun speaksForThePermissionManagerToTheMediaProviderOfEachUser() {
        val providers = mapOf(0 to PolicyAwareMediaProvider(), 10 to PolicyAwareMediaProvider())
        val host = FakeProviderHost { _, userId -> providers[userId] }
        val gateway = gatewayOn(host)

        gateway.refreshHiddenFolders("com.example.gallery", userId = 0)
        gateway.refreshHiddenFolders("com.example.editor", userId = 0)
        gateway.refreshHiddenFolders("com.example.gallery", userId = 10)

        assertEquals(listOf("com.example.gallery", "com.example.editor"), providers.getValue(0).forgotten)
        assertEquals(listOf("com.example.gallery"), providers.getValue(10).forgotten)
        assertEquals(listOf("get media 0", "get media 10"), host.calls)

        gateway.close()
        assertEquals(listOf("remove media 0", "remove media 10"), host.calls.drop(2).sorted())
    }

    @Test
    fun acceptsThatAMediaProviderWithoutHiddenFoldersDoesNotKnowTheNotice() {
        val ordinary = object : FakeRemoteProvider() {
            override fun onCall(authority: String, method: String, arg: String?, extras: Bundle?): Bundle? =
                throw UnsupportedOperationException("Unsupported call: $method")
        }

        gatewayOn(FakeProviderHost { _, _ -> ordinary }).refreshHiddenFolders("com.example.gallery", userId = 0)
    }

    @Test
    fun reportsANoticeThatDidNotArrive() {
        val gateway = gatewayOn(FakeProviderHost { _, _ -> null })

        assertThrows(IllegalStateException::class.java) { gateway.refreshHiddenFolders("com.example.gallery", 0) }
    }

    private fun gatewayOn(host: FakeProviderHost) = MediaProviderAccessGateway { userId ->
        ExternalContentProvider("media", userId, host.activityManager)
    }

    /** Checks the notice the way HyperOS's media provider does and notes whose refusals it would forget. */
    private class PolicyAwareMediaProvider : FakeRemoteProvider() {
        val forgotten = ArrayList<String>()

        override fun onCall(authority: String, method: String, arg: String?, extras: Bundle?): Bundle? {
            val isUnderstood = method == "notifyChanged" && callers.last() == "com.lbe.security.miui" && arg != null
            if (!isUnderstood) throw IllegalArgumentException("$method($arg) by ${callers.last()}")
            val parts = checkNotNull(arg).split("@")
            if (parts.size == 2) forgotten.add(parts.first())
            return null
        }
    }
}
