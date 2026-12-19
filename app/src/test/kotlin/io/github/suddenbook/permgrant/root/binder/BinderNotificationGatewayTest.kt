package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies BinderNotificationGateway's adaptive DND policy routing across Android 13-16
 * (INotificationManager) and Android 17+ (IContextualModeManager / "contextual_mode").
 */
class BinderNotificationGatewayTest {
    @Suppress("unused")
    private class SyntheticApi35NotificationManager {
        val grantedZenPackages = LinkedHashSet<String>()
        val calls = ArrayList<String>()

        fun areNotificationsEnabledForPackage(pkg: String, uid: Int): Boolean = true
        fun setNotificationsEnabledForPackage(pkg: String, uid: Int, enabled: Boolean) = Unit
        fun getEnabledZenPackages(): List<String> = grantedZenPackages.toList()
        fun isNotificationPolicyAccessGrantedForPackage(pkg: String): Boolean = pkg in grantedZenPackages
        fun setNotificationPolicyAccessGrantedForUser(pkg: String, userId: Int, granted: Boolean) {
            calls.add("nm:dnd:$pkg:$userId:$granted")
            if (granted) grantedZenPackages.add(pkg) else grantedZenPackages.remove(pkg)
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
        )

        assertFalse(gateway.isNotificationPolicyAccessGranted("com.example.dnd", 0))
        gateway.setNotificationPolicyAccessGranted("com.example.dnd", 0, true)
        assertTrue(gateway.isNotificationPolicyAccessGranted("com.example.dnd", 0))
        assertEquals(listOf("nm:dnd:com.example.dnd:0:true"), nm.calls)
    }

    @Test
    fun routesDndPolicyCallsToContextualModeManagerOnAndroid17() {
        val nm = SyntheticApi37LegacyNotificationManager()
        val modes = SyntheticApi37ContextualModeManager()
        val gateway = BinderNotificationGateway(
            notificationService = nm,
            contextualModeService = modes,
        )

        assertFalse(gateway.isNotificationPolicyAccessGranted("com.google.android.gm", 0))
        gateway.setNotificationPolicyAccessGranted("com.google.android.gm", 0, true)
        assertTrue(gateway.isNotificationPolicyAccessGranted("com.google.android.gm", 0))
        assertEquals(listOf("modes:dnd:com.google.android.gm:0:true"), modes.calls)
    }
}
