package io.github.suddenbook.permgrant.root.binder

import android.os.Bundle
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.binder.common.SecureSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies for which users hidden apps are looked up and whose switch counts for them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityServiceHiddenAppsGatewayTest {
    private val settings = SettingsStub()
    private val service = SyntheticSecurityService(
        mapOf(
            0 to listOf("com.example.bank", "com.example.diary"),
            10 to listOf("com.example.space"),
            999 to listOf("com.example.chat"),
        ),
    )

    @Test
    fun listsHiddenAppsOfTheUsersWhoHideNotificationsToo() {
        settings.values += mapOf(0 to "1", 10 to "0")
        val gateway = gatewayOn { service }

        assertEquals(setOf("com.example.bank", "com.example.diary"), gateway.listPackagesWithHiddenNotifications(0))
        assertEquals(emptySet<String>(), gateway.listPackagesWithHiddenNotifications(10))
        assertEquals("nobody has touched it", emptySet<String>(), gateway.listPackagesWithHiddenNotifications(11))
        assertEquals(listOf(0), service.askedFor)
    }

    @Test
    fun goesByTheSwitchOfTheMainUserForDualAppsAndListsThemAlongWithTheirOriginals() {
        val gateway = gatewayOn { service }
        val originals = setOf("com.example.bank", "com.example.diary")

        settings.values += mapOf(0 to "0", 999 to "1")
        assertEquals(emptySet<String>(), gateway.listPackagesWithHiddenNotifications(999))
        settings.values += mapOf(0 to "1", 999 to "0")
        assertEquals(originals + "com.example.chat", gateway.listPackagesWithHiddenNotifications(999))
        // A dual app that is hidden alone says nothing about its original.
        assertEquals(originals, gateway.listPackagesWithHiddenNotifications(0))
    }

    @Test
    fun failsOnlyWhereThereIsSomethingToAskTheServiceAbout() {
        val gateway = gatewayOn { error("no such service") }
        assertEquals(emptySet<String>(), gateway.listPackagesWithHiddenNotifications(0))

        settings.values += 0 to "1"
        assertThrows(IllegalStateException::class.java) { gateway.listPackagesWithHiddenNotifications(0) }
        assertThrows(IllegalStateException::class.java) {
            gatewayOn { "a service without the question" }.listPackagesWithHiddenNotifications(0)
        }
    }

    private fun gatewayOn(openSecurityService: () -> Any): SecurityServiceHiddenAppsGateway {
        val host = FakeProviderHost { _, _ -> settings }
        val secureSettings = SecureSettings(ExternalContentProvider("settings", 0, host.activityManager))
        return SecurityServiceHiddenAppsGateway(secureSettings, openSecurityService)
    }

    @Suppress("unused")
    private class SyntheticSecurityService(private val hiddenApps: Map<Int, List<String>>) {
        val askedFor = ArrayList<Int>()

        fun getAllPrivacyApps(userId: Int): List<String> {
            askedFor.add(userId)
            return hiddenApps[userId].orEmpty()
        }
    }

    private class SettingsStub : FakeRemoteProvider() {
        val values = HashMap<Int, String>()

        override fun onCall(authority: String, method: String, arg: String?, extras: Bundle?): Bundle {
            assertEquals("GET_secure privacy_apps_shield_message_enable", "$method $arg")
            return Bundle().apply { putString("value", values[extras!!.getInt("_user", -1)]) }
        }
    }
}
