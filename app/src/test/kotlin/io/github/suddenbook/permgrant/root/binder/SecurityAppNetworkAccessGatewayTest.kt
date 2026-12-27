package io.github.suddenbook.permgrant.root.binder

import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies how the network rules of the Security app are addressed, read and lifted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityAppNetworkAccessGatewayTest {
    private val securityApp = SecurityAppStub()
    private val gateway = gatewayTo(securityApp)
    private val app = app(userId = 0, uid = 10_123)
    private val dualApp = app(userId = 999, uid = 99_910_123)

    @Test
    fun tellsAnAppAndItsDualAppApart() {
        securityApp.rules[Pair("mobile 1", "com.example.chat")] = 1
        securityApp.rules[Pair("wifi", "com.example.chat&#99910123")] = 1

        assertEquals(listOf(false, false, true), Network.entries.map { gateway.isCutOff(app, it) })
        assertEquals(listOf(true, false, false), Network.entries.map { gateway.isCutOff(dualApp, it) })
        assertEquals(
            listOf(
                "content://com.miui.networkassistant.provider/wifi_firewall/com.example.chat",
                "content://com.miui.networkassistant.provider/mobile_firewall/0/com.example.chat",
                "content://com.miui.networkassistant.provider/mobile_firewall/1/com.example.chat",
                "content://com.miui.networkassistant.provider/wifi_firewall/com.example.chat%26%2399910123",
            ),
            securityApp.queried.take(4),
        )
    }

    @Test
    fun takesOnlyTheRuleThatBlocksForABlock() {
        val verdicts = listOf(-1, 0, 1, 2).map { rule ->
            securityApp.rules[Pair("wifi", "com.example.chat")] = rule
            gateway.isCutOff(app, Network.WIFI)
        }

        assertEquals(listOf(false, false, true, false), verdicts)
    }

    @Test
    fun hasNoAnswerAsLongAsTheServiceBehindTheProviderIsNotBound() {
        securityApp.isServiceBound = false

        assertNull(gateway.findNetworks())
        assertNull(gateway.isCutOff(app, Network.WIFI))
        assertFalse(gateway.reconnect(app, Network.WIFI))
    }

    @Test
    fun findsTheNetworksTheDeviceHasRulesFor() {
        assertEquals(Network.entries, gateway.findNetworks())
        assertEquals(
            listOf(Network.WIFI, Network.MOBILE_DATA_SIM_1),
            gatewayTo(SecurityAppStub(hasSecondSlot = false)).findNetworks(),
        )
        assertEquals(emptyList<Network>(), gatewayTo(null).findNetworks())
    }

    @Test
    fun liftsOneRuleAndSaysNothingAboutWhoAsked() {
        for (table in listOf("wifi", "mobile 0", "mobile 1")) {
            securityApp.rules[Pair(table, "com.example.chat")] = 1
            securityApp.rules[Pair(table, "com.example.chat&#99910123")] = 1
        }

        assertTrue(gateway.reconnect(dualApp, Network.WIFI))
        assertTrue(gateway.reconnect(app, Network.MOBILE_DATA_SIM_2))

        assertEquals(
            setOf(Pair("wifi", "com.example.chat&#99910123"), Pair("mobile 1", "com.example.chat")),
            securityApp.rules.filterValues { it != 1 }.keys,
        )
        assertEquals(
            listOf(setOf("wifi_rule"), setOf("mobile_rule", "mobile_rule_slot")),
            securityApp.changes.map { it.keySet() },
        )
    }

    @Test
    fun refusesAnAnswerThatIsAboutAnotherApp() {
        securityApp.garbleKeys = true

        assertThrows(IllegalStateException::class.java) { gateway.isCutOff(dualApp, Network.WIFI) }
    }

    private fun app(userId: Int, uid: Int) = InstalledAppDescriptor(
        packageName = "com.example.chat",
        userId = userId,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = 36,
    )

    private fun gatewayTo(provider: FakeRemoteProvider?): SecurityAppNetworkAccessGateway {
        val host = FakeProviderHost { _, _ -> provider }
        return SecurityAppNetworkAccessGateway(
            ExternalContentProvider("com.miui.networkassistant.provider", 0, host.activityManager),
        )
    }

    /**
     * The provider of the Security app with the quirks that matter to a caller: it ignores the columns it is asked for,
     * has no row until its service is bound, makes up a rule for a key it does not know, takes the slot of a change
     * from the values, and trips over a second slot the device does not have.
     */
    private class SecurityAppStub(private val hasSecondSlot: Boolean = true) : FakeRemoteProvider() {
        /** The rules by table and key. */
        val rules = HashMap<Pair<String, String>, Int>()
        val queried = ArrayList<String>()
        val changes = ArrayList<ContentValues>()
        var isServiceBound = true
        var garbleKeys = false

        override fun onQuery(uri: Uri, columns: List<String>): Cursor {
            queried.add(uri.toString())
            val isWifi = uri.pathSegments.first() == "wifi_firewall"
            val answer = MatrixCursor(arrayOf("package_name", if (isWifi) "wifi_rule" else "mobile_rule"))
            if (!isServiceBound) return answer
            val table = if (isWifi) "wifi" else mobileTable(uri.pathSegments[1].toInt())
            answer.addRow(arrayOf<Any>(keyIn(uri), rules[Pair(table, keyIn(uri))] ?: 0))
            return answer
        }

        override fun onUpdate(uri: Uri, values: ContentValues): Int {
            if (!isServiceBound) return 0
            changes.add(values)
            val isWifi = uri.pathSegments.first() == "wifi_firewall"
            val table = if (isWifi) "wifi" else mobileTable(values.getAsInteger("mobile_rule_slot")!!)
            val isBlock = values.getAsBoolean(if (isWifi) "wifi_rule" else "mobile_rule")!!
            rules[Pair(table, keyIn(uri))] = if (isBlock) 1 else 0
            return 1
        }

        private fun mobileTable(slot: Int): String {
            if (slot == 1 && !hasSecondSlot) throw NullPointerException("no rules for slot 1")
            return "mobile $slot"
        }

        private fun keyIn(uri: Uri): String {
            val name = uri.pathSegments.last()
            val key = uri.fragment?.let { fragment -> "$name#$fragment" } ?: name
            return if (garbleKeys) key.substringBefore('&') else key
        }
    }
}
