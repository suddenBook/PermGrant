package io.github.suddenbook.permgrant.root.binder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies BinderPermissionGateway's adaptive reflection across API 33, API 34, and API 35-37+
 * IPermissionManager method signatures.
 */
class BinderPermissionGatewayTest {
    @Suppress("unused")
    private class SyntheticApi33PermissionManager {
        val calls = ArrayList<String>()
        var flagsValue = 0x80

        fun getPermissionInfo(perm: String, opPkg: String, flags: Int): Any? = null
        fun grantRuntimePermission(pkg: String, perm: String, userId: Int) {
            calls.add("api33:grant:$pkg:$perm:$userId")
        }
        fun getPermissionFlags(pkg: String, perm: String, userId: Int): Int = flagsValue
        fun updatePermissionFlags(pkg: String, perm: String, mask: Int, values: Int, check: Boolean, userId: Int) {
            flagsValue = (flagsValue and mask.inv()) or (values and mask)
            calls.add("api33:update:$mask:$values:$userId")
        }
        fun addAllowlistedRestrictedPermission(pkg: String, perm: String, flags: Int, userId: Int): Boolean = true
        fun isAutoRevokeExempted(pkg: String, userId: Int): Boolean = true
        fun setAutoRevokeExempted(pkg: String, exempt: Boolean, userId: Int): Boolean = true
    }

    @Suppress("unused")
    private class SyntheticApi34PermissionManager {
        val calls = ArrayList<String>()
        var flagsValue = 0x20000

        fun getPermissionInfo(perm: String, opPkg: String, flags: Int): Any? = null
        fun grantRuntimePermission(pkg: String, perm: String, deviceId: Int, userId: Int) {
            calls.add("api34:grant:$pkg:$perm:dev=$deviceId:u=$userId")
        }
        fun getPermissionFlags(pkg: String, perm: String, deviceId: Int, userId: Int): Int = flagsValue
        fun updatePermissionFlags(pkg: String, perm: String, mask: Int, values: Int, check: Boolean, deviceId: Int, userId: Int) {
            flagsValue = (flagsValue and mask.inv()) or (values and mask)
            calls.add("api34:update:dev=$deviceId:u=$userId")
        }
        fun addAllowlistedRestrictedPermission(pkg: String, perm: String, flags: Int, userId: Int): Boolean = true
        fun isAutoRevokeExempted(pkg: String, userId: Int): Boolean = true
        fun setAutoRevokeExempted(pkg: String, exempt: Boolean, userId: Int): Boolean = true
    }

    @Suppress("unused")
    private class SyntheticApi37PermissionManager {
        val calls = ArrayList<String>()
        var flagsValue = 0x80

        fun getPermissionInfo(perm: String, opPkg: String, flags: Int): Any? = null
        fun grantRuntimePermission(pkg: String, perm: String, persistentDeviceId: String, userId: Int) {
            calls.add("api37:grant:$pkg:$perm:dev=$persistentDeviceId:u=$userId")
        }
        fun getPermissionFlags(pkg: String, perm: String, persistentDeviceId: String, userId: Int): Int = flagsValue
        fun updatePermissionFlags(
            pkg: String,
            perm: String,
            mask: Int,
            values: Int,
            check: Boolean,
            persistentDeviceId: String,
            userId: Int,
        ) {
            flagsValue = (flagsValue and mask.inv()) or (values and mask)
            calls.add("api37:update:dev=$persistentDeviceId:u=$userId")
        }
        fun addAllowlistedRestrictedPermission(pkg: String, perm: String, flags: Int, userId: Int): Boolean = true
        fun isAutoRevokeExempted(pkg: String, userId: Int): Boolean = true
        fun setAutoRevokeExempted(pkg: String, exempt: Boolean, userId: Int): Boolean = true
    }

    @Suppress("unused")
    private class SyntheticFlakyPermissionManager {
        var lookups = 0
        var failing = true

        fun getPermissionInfo(perm: String, opPkg: String, flags: Int): Any? {
            lookups++
            if (failing) throw IllegalStateException("permission service is busy")
            return null
        }
        fun grantRuntimePermission(pkg: String, perm: String, userId: Int) = Unit
        fun getPermissionFlags(pkg: String, perm: String, userId: Int): Int = 0
        fun updatePermissionFlags(pkg: String, perm: String, mask: Int, values: Int, check: Boolean, userId: Int) = Unit
        fun addAllowlistedRestrictedPermission(pkg: String, perm: String, flags: Int, userId: Int): Boolean = true
        fun isAutoRevokeExempted(pkg: String, userId: Int): Boolean = true
        fun setAutoRevokeExempted(pkg: String, exempt: Boolean, userId: Int): Boolean = true
    }

    @Test
    fun letsAFailedProtectionLookupReachTheCallerAndCachesOnlyAnswers() {
        val stub = SyntheticFlakyPermissionManager()
        val gateway = BinderPermissionGateway(stub)

        val error = assertThrows(IllegalStateException::class.java) {
            gateway.isDangerousPermission("com.example.permission.UNKNOWN")
        }
        assertEquals("permission service is busy", error.message)
        assertThrows(IllegalStateException::class.java) {
            gateway.isDangerousPermission("com.example.permission.UNKNOWN")
        }
        assertEquals(2, stub.lookups)

        stub.failing = false
        assertFalse(gateway.isDangerousPermission("com.example.permission.UNKNOWN"))
        assertFalse(gateway.isDangerousPermission("com.example.permission.UNKNOWN"))
        assertEquals(3, stub.lookups)
    }

    @Test
    fun adaptsCleanlyToApi33Signatures() {
        val stub = SyntheticApi33PermissionManager()
        val gateway = BinderPermissionGateway(stub)
        gateway.grantRuntimePermission("com.demo", "android.permission.CAMERA", 0)
        assertEquals(0x80, gateway.getPermissionFlags("com.demo", "android.permission.CAMERA", 0))
        gateway.updatePermissionFlags("com.demo", "android.permission.CAMERA", 0x80, 0, 0)
        assertEquals(0, gateway.getPermissionFlags("com.demo", "android.permission.CAMERA", 0))
        assertTrue(stub.calls.contains("api33:grant:com.demo:android.permission.CAMERA:0"))
    }

    @Test
    fun adaptsCleanlyToApi34IntDeviceIdSignatures() {
        val stub = SyntheticApi34PermissionManager()
        val gateway = BinderPermissionGateway(stub)
        gateway.grantRuntimePermission("com.demo", "android.permission.CAMERA", 10)
        assertEquals(0x20000, gateway.getPermissionFlags("com.demo", "android.permission.CAMERA", 10))
        gateway.updatePermissionFlags("com.demo", "android.permission.CAMERA", 0x20000, 0, 10)
        assertEquals(0, gateway.getPermissionFlags("com.demo", "android.permission.CAMERA", 10))
        assertTrue(stub.calls.contains("api34:grant:com.demo:android.permission.CAMERA:dev=0:u=10"))
    }

    @Test
    fun adaptsCleanlyToApi35To37PersistentDeviceIdSignatures() {
        val stub = SyntheticApi37PermissionManager()
        val gateway = BinderPermissionGateway(stub)
        gateway.grantRuntimePermission("com.demo", "android.permission.CAMERA", 0)
        assertEquals(0x80, gateway.getPermissionFlags("com.demo", "android.permission.CAMERA", 0))
        gateway.updatePermissionFlags("com.demo", "android.permission.CAMERA", 0x80, 0, 0)
        assertEquals(0, gateway.getPermissionFlags("com.demo", "android.permission.CAMERA", 0))
        assertTrue(stub.calls.contains("api37:grant:com.demo:android.permission.CAMERA:dev=default:0:u=0"))
    }
}
