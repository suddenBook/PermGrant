package io.github.suddenbook.permgrant.root.binder

import android.os.DeadObjectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Verifies BinderNotificationGateway's adaptive DND policy routing across Android 13-16
 * (INotificationManager) and Android 17+ (IContextualModeManager / "contextual_mode"), and how the per-user
 * picture from the service dump takes precedence over the calling-user-only Binder queries.
 */
class BinderNotificationGatewayTest {
    @Suppress("unused")
    private class SyntheticApi35NotificationManager {
        val grantedZenPackages = LinkedHashSet<String>()
        val calls = ArrayList<String>()

        fun areNotificationsEnabledForPackage(pkg: String, uid: Int): Boolean = true
        fun setNotificationsEnabledForPackage(pkg: String, uid: Int, enabled: Boolean) = Unit
        fun getEnabledZenPackages(): List<String> {
            calls.add("nm:zen-list")
            return grantedZenPackages.toList()
        }
        fun isNotificationPolicyAccessGrantedForPackage(pkg: String): Boolean = pkg in grantedZenPackages
        fun setNotificationPolicyAccessGrantedForUser(pkg: String, userId: Int, granted: Boolean) {
            calls.add("nm:dnd:$pkg:$userId:$granted")
            if (granted) grantedZenPackages.add(pkg) else grantedZenPackages.remove(pkg)
        }
    }

    @Suppress("unused")
    private class SyntheticApi33NotificationManager {
        val grantedPackages = LinkedHashSet<String>()
        val calls = ArrayList<String>()

        fun areNotificationsEnabledForPackage(pkg: String, uid: Int): Boolean = true
        fun setNotificationsEnabledForPackage(pkg: String, uid: Int, enabled: Boolean) = Unit
        fun isNotificationPolicyAccessGrantedForPackage(pkg: String): Boolean {
            calls.add("nm:query:$pkg")
            return pkg in grantedPackages
        }
    }

    @Suppress("unused")
    private class SyntheticApi37LegacyNotificationManager {
        fun areNotificationsEnabledForPackage(pkg: String, uid: Int): Boolean = true
        fun setNotificationsEnabledForPackage(pkg: String, uid: Int, enabled: Boolean) = Unit
        fun getEnabledZenPackages(): List<String> {
            throw IllegalStateException("refactor_modes_code is enabled")
        }
        fun isNotificationPolicyAccessGrantedForPackage(pkg: String): Boolean {
            throw IllegalStateException("refactor_modes_code is enabled")
        }
        fun setNotificationPolicyAccessGrantedForUser(pkg: String, userId: Int, granted: Boolean) {
            throw IllegalStateException("refactor_modes_code is enabled")
        }
    }

    @Suppress("unused")
    private class SyntheticNotificationManagerWithoutPolicyQueries {
        fun areNotificationsEnabledForPackage(pkg: String, uid: Int): Boolean = true
        fun setNotificationsEnabledForPackage(pkg: String, uid: Int, enabled: Boolean) = Unit
        fun getEnabledNotificationListeners(userId: Int): List<Any>? = null
    }

    @Suppress("unused")
    private class SyntheticDeadNotificationManager {
        fun areNotificationsEnabledForPackage(pkg: String, uid: Int): Boolean = true
        fun setNotificationsEnabledForPackage(pkg: String, uid: Int, enabled: Boolean) = Unit
        fun getEnabledZenPackages(): List<String> = throw DeadObjectException()
    }

    @Suppress("unused")
    private class SyntheticApi37ContextualModeManager {
        val grantedZenPackages = LinkedHashSet<String>()
        val calls = ArrayList<String>()

        fun getEnabledZenPackages(): List<String> = grantedZenPackages.toList()
        fun isNotificationPolicyAccessGrantedForPackage(pkg: String): Boolean = pkg in grantedZenPackages
        fun setNotificationPolicyAccessGrantedForUser(pkg: String, userId: Int, granted: Boolean) {
            calls.add("modes:dnd:$pkg:$userId:$granted")
            if (granted) grantedZenPackages.add(pkg) else grantedZenPackages.remove(pkg)
        }
    }

    @Test
    fun usesNotificationManagerForDndOnApi33To36WhenContextualModeServiceAbsent() {
        val nm = SyntheticApi35NotificationManager()
        val gateway = BinderNotificationGateway(
            notificationService = nm,
            contextualModeService = null,
            readNotificationDump = { null },
        )

        assertEquals(false, gateway.readNotificationPolicyAccess().isGranted("com.example.dnd", 0))
        gateway.setNotificationPolicyAccessGranted("com.example.dnd", 0, true)
        assertEquals(true, gateway.readNotificationPolicyAccess().isGranted("com.example.dnd", 0))
        assertEquals(listOf("nm:zen-list", "nm:dnd:com.example.dnd:0:true", "nm:zen-list"), nm.calls)
    }

    @Test
    fun routesDndPolicyCallsToContextualModeManagerOnAndroid17() {
        val nm = SyntheticApi37LegacyNotificationManager()
        val modes = SyntheticApi37ContextualModeManager()
        val gateway = BinderNotificationGateway(
            notificationService = nm,
            contextualModeService = modes,
            readNotificationDump = { null },
        )

        assertEquals(false, gateway.readNotificationPolicyAccess().isGranted("com.google.android.gm", 0))
        gateway.setNotificationPolicyAccessGranted("com.google.android.gm", 0, true)
        assertEquals(true, gateway.readNotificationPolicyAccess().isGranted("com.google.android.gm", 0))
        assertEquals(listOf("modes:dnd:com.google.android.gm:0:true"), modes.calls)
    }

    @Test
    fun answersEveryUserFromTheDumpWithoutAskingTheBinderBackends() {
        val nm = SyntheticApi35NotificationManager().apply { grantedZenPackages.add("com.binder.only") }
        val gateway = BinderNotificationGateway(
            notificationService = nm,
            contextualModeService = null,
            readNotificationDump = { SAMPLE_DUMP },
        )

        val access = gateway.readNotificationPolicyAccess()
        assertEquals(true, access.isGranted("com.a", 0))
        assertEquals(true, access.isGranted("com.d", 0))
        assertEquals(false, access.isGranted("com.binder.only", 0))
        assertEquals(true, access.isGranted("com.google.android.ext.services", 95))
        assertEquals(false, access.isGranted("com.a", 95))
        assertEquals(true, access.isGranted("com.google.android.ext.services", 150))
        assertEquals(false, access.isGranted("com.a", 10))
        assertEquals(emptyList<String>(), nm.calls)
    }

    @Test
    fun leavesOtherUsersUnknownAndAsksTheBinderBackendOnceForUserZeroWhenTheDumpIsUnusable() {
        val nm = SyntheticApi35NotificationManager().apply { grantedZenPackages.add("com.a") }
        for (unusableDump in listOf(null, "", "Can't find service: notification")) {
            nm.calls.clear()
            val gateway = BinderNotificationGateway(
                notificationService = nm,
                contextualModeService = null,
                readNotificationDump = { unusableDump },
            )

            val access = gateway.readNotificationPolicyAccess()
            assertEquals(true, access.isGranted("com.a", 0))
            assertEquals(false, access.isGranted("com.b", 0))
            assertEquals(false, access.isGranted("com.c", 0))
            assertNull(access.isGranted("com.a", 95))
            assertNull(access.isGranted("com.b", 150))
            assertEquals(listOf("nm:zen-list"), nm.calls)
        }
    }

    @Test
    fun asksPerPackageForUserZeroWhenTheBackendHasNoListQuery() {
        val nm = SyntheticApi33NotificationManager().apply { grantedPackages.add("com.a") }
        val gateway = BinderNotificationGateway(
            notificationService = nm,
            contextualModeService = null,
            readNotificationDump = { null },
        )

        val access = gateway.readNotificationPolicyAccess()
        assertEquals(true, access.isGranted("com.a", 0))
        assertEquals(false, access.isGranted("com.b", 0))
        assertNull(access.isGranted("com.a", 10))
        assertEquals(listOf("nm:query:com.a", "nm:query:com.b"), nm.calls)
    }

    @Test
    fun failsForUserZeroInsteadOfAnsweringUnknownWhenNoBackendAnswers() {
        val refusing = BinderNotificationGateway(
            notificationService = SyntheticApi37LegacyNotificationManager(),
            contextualModeService = null,
            readNotificationDump = { null },
        ).readNotificationPolicyAccess()
        val refusal = assertThrows(IllegalStateException::class.java) { refusing.isGranted("com.a", 0) }
        assertEquals("refactor_modes_code is enabled", refusal.message)
        assertNull(refusing.isGranted("com.a", 10))

        val withoutQueries = BinderNotificationGateway(
            notificationService = SyntheticNotificationManagerWithoutPolicyQueries(),
            contextualModeService = null,
            readNotificationDump = { null },
        ).readNotificationPolicyAccess()
        assertThrows(UnsupportedOperationException::class.java) { withoutQueries.isGranted("com.a", 0) }
        assertNull(withoutQueries.isGranted("com.a", 10))
    }

    @Test
    fun letsADeadSystemServerShowThroughTheFallbackChain() {
        val gateway = BinderNotificationGateway(
            notificationService = SyntheticDeadNotificationManager(),
            contextualModeService = null,
            readNotificationDump = { null },
        )

        assertThrows(DeadObjectException::class.java) { gateway.readNotificationPolicyAccess() }
    }

    @Test
    fun refusesToReadAMissingListOfEnabledListenersAsAnEmptyOne() {
        val gateway = BinderNotificationGateway(
            notificationService = SyntheticNotificationManagerWithoutPolicyQueries(),
            contextualModeService = null,
            readNotificationDump = { null },
        )

        assertThrows(IllegalStateException::class.java) { gateway.getEnabledNotificationListeners(0) }
    }

    @Test
    fun refusesToListEnabledListenersWhenThePlatformHasNoSuchQuery() {
        val gateway = BinderNotificationGateway(
            notificationService = SyntheticApi35NotificationManager(),
            contextualModeService = null,
            readNotificationDump = { null },
        )

        assertThrows(UnsupportedOperationException::class.java) { gateway.getEnabledNotificationListeners(0) }
    }

    private companion object {
        val SAMPLE_DUMP = """
            |  Condition providers:
            |    Allowed condition providers:
            |      com.a:com.b:com.c (user: 0 isPrimary: true)
            |      com.d:com.b (user: 0 isPrimary: false)
            |    Approved uids for user 0: [10369, 10374]
            |      com.google.android.ext.services (user: 95 isPrimary: false)
            |    Approved uids for user 95: []
            |      com.google.android.ext.services (user: 150 isPrimary: false)
            |    Approved uids for user 150: [15010342]
            |    Has user set:
            |      userId=0 value={com.a=true}
            |    All condition providers (1) enabled for current profiles:
        """.trimMargin()
    }
}
