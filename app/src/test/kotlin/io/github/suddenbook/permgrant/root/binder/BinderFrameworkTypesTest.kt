package io.github.suddenbook.permgrant.root.binder

import android.content.pm.PermissionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Runs the binder adapters against real framework classes: the typed PermissionInfo they read and the hidden
 * AppOpsManager tables they reflect.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BinderFrameworkTypesTest {
    @Suppress("unused")
    private class SyntheticPermissionManager(private val protectionLevels: Map<String, Int>) {
        var lookups = 0

        fun getPermissionInfo(perm: String, opPkg: String, flags: Int): PermissionInfo? {
            lookups++
            val level = protectionLevels[perm] ?: return null
            return permissionInfo(perm, level)
        }
        fun grantRuntimePermission(pkg: String, perm: String, deviceId: String, userId: Int) = Unit
        fun getPermissionFlags(pkg: String, perm: String, deviceId: String, userId: Int): Int = 0
        fun updatePermissionFlags(
            pkg: String,
            perm: String,
            mask: Int,
            values: Int,
            check: Boolean,
            deviceId: String,
            userId: Int,
        ) = Unit
        fun addAllowlistedRestrictedPermission(pkg: String, perm: String, flags: Int, userId: Int): Boolean = true
        fun isAutoRevokeExempted(pkg: String, userId: Int): Boolean = true
        fun setAutoRevokeExempted(pkg: String, exempt: Boolean, userId: Int): Boolean = true

        @Suppress("DEPRECATION")
        private fun permissionInfo(permissionName: String, level: Int): PermissionInfo = PermissionInfo().apply {
            name = permissionName
            protectionLevel = level
        }
    }

    @Suppress("unused")
    private class SyntheticAppOpsService {
        fun checkOperation(code: Int, uid: Int, packageName: String): Int = 0
        fun setMode(code: Int, uid: Int, packageName: String, mode: Int) = Unit
        fun setUidMode(code: Int, uid: Int, mode: Int) = Unit
    }

    @Test
    fun readsTheBaseProtectionOfATypedPermissionInfoAndCachesTheAnswer() {
        val stub = SyntheticPermissionManager(
            mapOf(
                "android.permission.CAMERA" to PermissionInfo.PROTECTION_DANGEROUS,
                "android.permission.ACCESS_FINE_LOCATION" to
                    (PermissionInfo.PROTECTION_DANGEROUS or PermissionInfo.PROTECTION_FLAG_INSTANT),
                "android.permission.INTERNET" to PermissionInfo.PROTECTION_NORMAL,
                "android.permission.WRITE_SETTINGS" to
                    (PermissionInfo.PROTECTION_SIGNATURE or PermissionInfo.PROTECTION_FLAG_APPOP),
            ),
        )
        val gateway = BinderPermissionGateway(stub)

        assertTrue(gateway.isDangerousPermission("android.permission.CAMERA"))
        assertTrue(gateway.isDangerousPermission("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(gateway.isDangerousPermission("android.permission.INTERNET"))
        assertFalse(gateway.isDangerousPermission("android.permission.WRITE_SETTINGS"))
        assertFalse(gateway.isDangerousPermission("com.example.permission.UNDEFINED"))
        assertEquals(5, stub.lookups)

        assertTrue(gateway.isDangerousPermission("android.permission.CAMERA"))
        assertFalse(gateway.isDangerousPermission("com.example.permission.UNDEFINED"))
        assertEquals(5, stub.lookups)
    }

    @Test
    fun marksAnOpAsCanonicalOnlyWhenItsPermissionMapsBackToIt() {
        val catalog = BinderAppOpsGateway(SyntheticAppOpsService()).discoverAppOps().associateBy { it.opName }

        val coarseLocation = catalog.getValue("COARSE_LOCATION")
        assertEquals("android.permission.ACCESS_COARSE_LOCATION", coarseLocation.permission)
        assertTrue(coarseLocation.isCanonicalForPermission)
        assertTrue(catalog.getValue("POST_NOTIFICATION").isCanonicalForPermission)
        assertTrue(catalog.getValue("SYSTEM_ALERT_WINDOW").isCanonicalForPermission)

        val readIccSms = catalog.getValue("READ_ICC_SMS")
        assertEquals(catalog.getValue("READ_SMS").permission, readIccSms.permission)
        assertTrue(catalog.getValue("READ_SMS").isCanonicalForPermission)
        assertFalse(readIccSms.isCanonicalForPermission)

        assertEquals("android.permission.ACCESS_WIFI_STATE", catalog.getValue("WIFI_SCAN").permission)
        assertFalse(catalog.getValue("WIFI_SCAN").isCanonicalForPermission)
        assertFalse(catalog.getValue("RUN_IN_BACKGROUND").isCanonicalForPermission)
    }
}
