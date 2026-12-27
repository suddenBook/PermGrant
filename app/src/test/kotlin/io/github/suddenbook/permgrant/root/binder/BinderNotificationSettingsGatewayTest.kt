package io.github.suddenbook.permgrant.root.binder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import io.github.suddenbook.permgrant.fakes.FakeProviderHost
import io.github.suddenbook.permgrant.fakes.FakeRemoteProvider
import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor
import io.github.suddenbook.permgrant.root.binder.common.ExternalContentProvider
import io.github.suddenbook.permgrant.root.binder.common.SecureSettings
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Verifies what is read from Android's own notification settings, against the framework's interfaces and classes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BinderNotificationSettingsGatewayTest {
    /** Channel groups by package and uid. */
    private val groups = HashMap<Pair<String, Int>, List<NotificationChannelGroup>>()
    private val badges = HashMap<Pair<String, Int>, Boolean>()
    private var pushServiceUid = 10_111

    /** What a transaction that failed looks like, and whether the service behind it can still be reached. */
    private var isAnswerTooLarge = false
    private var isServiceAlive = true
    private val settings = SettingsStub()
    private val host = FakeProviderHost { _, _ -> settings }

    private val notificationService = frameworkService("android.app.INotificationManager") { name, args ->
        when (name) {
            "getNotificationChannelGroupsForPackage" -> {
                assertEquals("deleted channels stay out", false, args[2])
                if (isAnswerTooLarge) throw DeadObjectException()
                parceled(groups[args[0] to args[1]].orEmpty())
            }
            "canShowBadge" -> badges[args[0] to args[1]] ?: true
            "setShowBadge" -> null.also { badges[args[0] as String to args[1] as Int] = args[2] as Boolean }
            "asBinder" -> object : Binder() {
                override fun pingBinder(): Boolean = isServiceAlive
            }
            else -> error("unexpected call of $name")
        }
    }

    private val gateway = BinderNotificationSettingsGateway(
        notificationService = notificationService,
        userManagerService = frameworkService("android.os.IUserManager") { name, args ->
            assertEquals("getProfileParent", name)
            if (args[0] == WORK_PROFILE) userInfo(id = 0) else null
        },
        packageManagerService = frameworkService("android.content.pm.IPackageManager") { name, args ->
            assertEquals(listOf("getPackageUid", "com.xiaomi.xmsf", 0L), listOf(name, args[0], args[1]))
            if (pushServiceUid < 0) pushServiceUid else args[2] as Int * 100_000 + pushServiceUid
        },
        secureSettings = SecureSettings(ExternalContentProvider("settings", 0, host.activityManager)),
    )

    @Test
    fun describesWhatAChannelAsksForAndTreatsABlockedGroupLikeBlockedChannels() {
        val messages = channel("messages", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            enableLights(true)
        }
        val silent = channel("silent", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) }
        val copyForAlice = channel("messages : alice", NotificationManager.IMPORTANCE_HIGH)
            .apply { setConversationId("messages", "alice") }
        val bobsOwn = channel("bob", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { setConversationId("messages", "bob") }
        groups["com.example.chat" to 10_300] = listOf(
            group("chats", messages, copyForAlice, bobsOwn),
            group("ads", channel("offers", NotificationManager.IMPORTANCE_HIGH), isBlocked = true),
            group(null, silent),
        )

        assertEquals(
            listOf(
                NotificationChannelDescriptor("messages", 4, hasSound = true, vibrates = true, showsLight = true),
                NotificationChannelDescriptor("bob", 3, hasSound = true),
                NotificationChannelDescriptor("offers", 0, hasSound = true),
                NotificationChannelDescriptor("silent", 2),
            ),
            gateway.listChannels("com.example.chat", 10_300),
        )
    }

    @Test
    fun recognizesAChannelThatWasTurnedDownByHand() {
        val lostPopUps = channel("lost pop-ups", NotificationManager.IMPORTANCE_DEFAULT, wasImportance = 4, locked = 4)
        val neverHadThem = channel("never had them", NotificationManager.IMPORTANCE_LOW, wasImportance = 3, locked = 4)
        val newSound = channel("new sound", NotificationManager.IMPORTANCE_DEFAULT, wasImportance = 4, locked = 32)
        val switchedOff = channel("switched off", NotificationManager.IMPORTANCE_NONE, wasImportance = 4, locked = 4)
        val hidden = channel("hidden", NotificationManager.IMPORTANCE_DEFAULT, locked = 2)
            .apply { lockscreenVisibility = Notification.VISIBILITY_SECRET }
        val secretByTheApp = channel("secret by the app", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { lockscreenVisibility = Notification.VISIBILITY_SECRET }
        groups["com.example.chat" to 10_300] =
            listOf(group(null, lostPopUps, neverHadThem, newSound, switchedOff, hidden, secretByTheApp))

        val lowered = gateway.listChannels("com.example.chat", 10_300).filter { it.isLoweredByHand }

        assertEquals(listOf("lost pop-ups", "hidden"), lowered.map { it.id })
    }

    @Test
    fun handsTheChannelsOfThePushServiceToTheAppsTheyStandFor() {
        val pushUid = 99_900_000 + pushServiceUid
        val own = channel("service", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) }
        val kept = channel("mipush_com.example.chat_high", NotificationManager.IMPORTANCE_HIGH)
        val other = channel("mipush_com.example.chatter_high", NotificationManager.IMPORTANCE_HIGH)
        groups["com.xiaomi.xmsf" to pushUid] = listOf(group(null, own, kept, other))

        val pushChannels = gateway.listPushChannels(setOf("com.example.chat", "com.example.news"), 999)

        assertEquals(setOf("com.example.chat"), pushChannels.keys)
        assertEquals(listOf(kept.id), pushChannels.getValue("com.example.chat").map { it.id })
        assertEquals(listOf(own.id), gateway.listChannels("com.xiaomi.xmsf", pushUid).map { it.id })

        pushServiceUid = -1
        assertTrue(gateway.listPushChannels(setOf("com.example.chat"), 999).isEmpty())
    }

    @Test
    fun takesAnAnswerThatIsTooLargeForAFailureAndNotForTheEndOfSystemServer() {
        isAnswerTooLarge = true
        assertThrows(IllegalStateException::class.java) { gateway.listChannels("com.example.crowded", 10_300) }

        isServiceAlive = false
        assertThrows(DeadObjectException::class.java) { gateway.listChannels("com.example.crowded", 10_300) }
    }

    @Test
    fun knowsWhoShowsTheNotificationsOfAUser() {
        assertNull(gateway.parentOf(0))
        assertEquals(0, gateway.parentOf(WORK_PROFILE))
        assertEquals("the dual apps, whatever the user manager says", 0, gateway.parentOf(999))
    }

    @Test
    fun allowsABadgeForOneCopyOfAnApp() {
        badges["com.example.chat" to 10_300] = false
        badges["com.example.chat" to 1_010_300] = false

        gateway.allowBadge("com.example.chat", 10_300)

        assertTrue(gateway.isBadgeAllowed("com.example.chat", 10_300))
        assertFalse(gateway.isBadgeAllowed("com.example.chat", 1_010_300))
    }

    @Test
    fun readsPerUserWhetherTheLockScreenShowsNotifications() {
        settings.values += mapOf(0 to "1", 10 to "0")

        assertEquals(
            mapOf(0 to false, 10 to true, 11 to false),
            listOf(0, 10, 11).associateWith(gateway::hidesLockScreenNotifications),
        )
        assertEquals(host.calls.count { it == "get settings 0" }, host.calls.count { it == "remove settings 0" })
    }

    private fun channel(id: String, importance: Int, wasImportance: Int = importance, locked: Int = 0) =
        NotificationChannel(id, id, importance).also { channel ->
            callHidden(channel, "setOriginalImportance", wasImportance)
            callHidden(channel, "lockFields", locked)
        }

    private fun group(id: String?, vararg channels: NotificationChannel, isBlocked: Boolean = false) =
        NotificationChannelGroup(id, id).also { group ->
            callHidden(group, "setBlocked", isBlocked)
            for (channel in channels) {
                NotificationChannelGroup::class.java.getMethod("addChannel", NotificationChannel::class.java)
                    .invoke(group, channel)
            }
        }

    private fun callHidden(target: Any, setter: String, value: Any) {
        target.javaClass.getMethod(setter, value.javaClass.kotlin.javaPrimitiveType).invoke(target, value)
    }

    private fun userInfo(id: Int): Any = Class.forName("android.content.pm.UserInfo")
        .getConstructor(Int::class.javaPrimitiveType, String::class.java, Int::class.javaPrimitiveType)
        .newInstance(id, "user $id", 0)

    private fun parceled(items: List<Any>): Any =
        Class.forName("android.content.pm.ParceledListSlice").getConstructor(List::class.java).newInstance(items)

    private fun frameworkService(name: String, answer: (name: String, args: Array<Any?>) -> Any?): Any {
        val type = Class.forName(name)
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            answer(method.name, args ?: emptyArray())
        }
    }

    private class SettingsStub : FakeRemoteProvider() {
        val values = HashMap<Int, String>()

        override fun onCall(authority: String, method: String, arg: String?, extras: Bundle?): Bundle {
            assertEquals("GET_secure lock_screen_show_notifications", "$method $arg")
            return Bundle().apply { putString("value", values[extras!!.getInt("_user", -1)]) }
        }
    }

    private companion object {
        const val WORK_PROFILE = 10
    }
}
