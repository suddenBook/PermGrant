package io.github.suddenbook.permgrant.root.binder

import android.os.Bundle
import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies the requests to SystemUI's provider against a copy of how that provider reads them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SystemUiNotificationFilterGatewayTest {
    private val systemUi = SystemUiStub()
    private val host = FakeProviderHost { _, userId -> systemUi.takeIf { userId != USER_WITHOUT_SYSTEM_UI } }
    private val gateway = SystemUiNotificationFilterGateway { userId ->
        ExternalContentProvider("statusbar.notification", userId, host.activityManager)
    }

    @Test
    fun switchesOnWhatItReadsAndNothingElse() {
        for (switch in NotificationDisplaySwitch.entries) {
            for (channelId in listOf(null, "messages").take(if (switch.isPerChannel) 2 else 1)) {
                systemUi.on.clear()
                assertFalse("$switch", gateway.isOn(switch, "com.example.chat", channelId, 0))

                gateway.switchOn(switch, "com.example.chat", channelId, 0)

                assertTrue("$switch", gateway.isOn(switch, "com.example.chat", channelId, 0))
                assertEquals(1, systemUi.on.size)
                assertTrue(systemUi.on.single().endsWith(" com.example.chat ${channelId ?: "-"}"))
            }
        }
        assertEquals(emptyList<String>(), systemUi.off)
    }

    @Test
    fun offersEverySwitchThatAnswersWithoutAskingAboutPermanentNotifications() {
        assertEquals(NotificationDisplaySwitch.entries.toSet(), gateway.switchesOf(0))
        assertTrue("canShowOngoing" !in systemUi.methods)

        systemUi.unknownMethods.add("canShowFocus")
        assertEquals(
            NotificationDisplaySwitch.entries.toSet() - NotificationDisplaySwitch.SPOTLIGHT,
            gateway.switchesOf(0),
        )
    }

    @Test
    fun takesAnEmptyAnswerForAFailureAndNotForOff() {
        systemUi.unknownMethods.add("canFloat")

        assertThrows(IllegalStateException::class.java) {
            gateway.isOn(NotificationDisplaySwitch.POP_UP, "com.example.chat", null, 0)
        }
    }

    @Test
    fun asksTheSystemUiOfEachUserAndLetsGoOfItAgain() {
        assertEquals(emptySet<NotificationDisplaySwitch>(), gateway.switchesOf(USER_WITHOUT_SYSTEM_UI))
        host.calls.clear()

        gateway.isOn(NotificationDisplaySwitch.SPOTLIGHT, "com.example.chat", null, 999)
        gateway.isOn(NotificationDisplaySwitch.SPOTLIGHT, "com.example.other", null, 999)
        gateway.release(999)
        gateway.release(0)

        assertEquals(listOf("get statusbar.notification 999", "remove statusbar.notification 999"), host.calls)
    }

    /** Reads requests and names answers like NotificationProvider in SystemUI. */
    private class SystemUiStub : FakeRemoteProvider() {
        val on = LinkedHashSet<String>()
        val off = ArrayList<String>()
        val methods = ArrayList<String>()
        val unknownMethods = HashSet<String>()

        override fun onCall(authority: String, method: String, extras: Bundle): Bundle {
            methods.add(method)
            if (method in unknownMethods) return Bundle.EMPTY
            val entry = "${extras.getString("package")} ${extras.getString("channel_id") ?: "-"}"
            return when (method) {
                "canFloat" -> answer("canShowFloat", "float $entry")
                "canShowOnKeyguard" -> answer("canShowOnKeyguard", "keyguard $entry")
                "canShowBadge" -> answer("canShowBadge", "message $entry")
                "canShowFocus" -> answer("canShowFocus", "focus $entry")
                "canShowOngoing" -> answer("canShowOngoing", "ongoing $entry")
                "canSound" -> answer("canSound", "sound $entry")
                "canVibrate" -> answer("canVibrate", "vibrate $entry")
                "canLights" -> answer("canLights", "led $entry")
                "setFloat" -> store("float $entry", extras.getBoolean("canShowFloat", false))
                "setShowOnKeyguard" -> store("keyguard $entry", extras.getBoolean("canShowOnKeyguard", false))
                "setShowBadge" -> store("message $entry", extras.getBoolean("canShowBadge", false))
                "setShowFocus" -> store("focus $entry", extras.getBoolean("canShowFocus", false))
                "setShowOngoing" -> store("ongoing $entry", extras.getBoolean("canShowOngoing", true))
                "setSound" -> store("sound $entry", extras.getBoolean("canSound", false))
                "setVibrate" -> store("vibrate $entry", extras.getBoolean("canVibrate", false))
                "setLights" -> store("led $entry", extras.getBoolean("canLights", false))
                else -> Bundle.EMPTY
            }
        }

        private fun answer(name: String, entry: String) = Bundle().apply { putBoolean(name, entry in on) }

        private fun store(entry: String, isOn: Boolean): Bundle {
            if (isOn) on.add(entry) else off.add(entry)
            return Bundle.EMPTY
        }
    }

    private companion object {
        const val USER_WITHOUT_SYSTEM_UI = 10
    }
}
