package io.github.suddenbook.permgrant.root.binder

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies that BinderPackageGateway reads the public SDK parcelables IPackageManager returns, and how it decides
 * that a package has its uid to itself.
 */
class BinderPackageGatewayTest {
    @Suppress("unused")
    private class SyntheticPackageManager(
        private val packages: List<PackageInfo> = emptyList(),
        private val services: List<ResolveInfo> = emptyList(),
    ) {
        fun getInstalledPackages(flags: Long, userId: Int): List<PackageInfo> = packages
        fun checkPermission(permission: String, packageName: String, userId: Int): Int = 0
        fun queryIntentServices(intent: Intent, resolvedType: String?, flags: Long, userId: Int): List<ResolveInfo> =
            services
    }

    @Suppress("unused")
    private class SyntheticPackageManagerWithoutServiceQuery {
        fun getInstalledPackages(flags: Long, userId: Int): List<PackageInfo> = emptyList()
        fun checkPermission(permission: String, packageName: String, userId: Int): Int = 0
    }

    @Test
    fun mapsPackageAndApplicationFieldsOfEveryInstalledPackage() {
        val gateway = BinderPackageGateway(
            SyntheticPackageManager(
                packages = listOf(
                    packageInfo(
                        name = "com.example.app",
                        uid = 1_010_123,
                        targetSdk = 34,
                        permissions = arrayOf("android.permission.CAMERA", "android.permission.INTERNET"),
                    ),
                    packageInfo(
                        name = "com.android.resident",
                        uid = 1_010_124,
                        flags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_PERSISTENT,
                    ),
                    PackageInfo().apply { packageName = "com.example.broken" },
                ),
            ),
        )

        val installed = gateway.getInstalledPackages(userId = 10)
        assertEquals(listOf("com.example.app", "com.android.resident"), installed.map { it.packageName })

        val app = installed[0]
        assertEquals(10, app.userId)
        assertEquals(1_010_123, app.uid)
        assertEquals(34, app.targetSdkVersion)
        assertEquals(listOf("android.permission.CAMERA", "android.permission.INTERNET"), app.requestedPermissions)
        assertFalse(app.isSystemApp)
        assertFalse(app.isPersistent)

        val resident = installed[1]
        assertTrue(resident.isSystemApp)
        assertTrue(resident.isPersistent)
        assertEquals(emptyList<String>(), resident.requestedPermissions)
    }

    @Test
    fun marksAUidAsDedicatedOnlyWithoutASharedUserAndWithoutAnotherPackageOnIt() {
        val gateway = BinderPackageGateway(
            SyntheticPackageManager(
                packages = listOf(
                    packageInfo(name = "com.example.alone", uid = 10_001),
                    packageInfo(name = "com.example.shared.one", uid = 10_002, sharedUserId = "com.example.shared"),
                    packageInfo(name = "com.example.shared.two", uid = 10_002, sharedUserId = "com.example.shared"),
                    packageInfo(name = "com.example.shared.single", uid = 10_003, sharedUserId = "com.example.other"),
                    packageInfo(name = "com.example.same.uid.one", uid = 10_004),
                    packageInfo(name = "com.example.same.uid.two", uid = 10_004),
                ),
            ),
        )

        val dedicated = gateway.getInstalledPackages(userId = 0).associate { it.packageName to it.hasDedicatedUid }
        assertEquals(
            mapOf(
                "com.example.alone" to true,
                "com.example.shared.one" to false,
                "com.example.shared.two" to false,
                "com.example.shared.single" to false,
                "com.example.same.uid.one" to false,
                "com.example.same.uid.two" to false,
            ),
            dedicated,
        )
    }

    @Test
    fun listsOnlyServicesGuardedByTheListenerBindPermissionOnce() {
        val listener = resolvedService("com.example.wear", "com.example.wear.Listener")
        val gateway = BinderPackageGateway(
            SyntheticPackageManager(
                services = listOf(
                    listener,
                    listener,
                    resolvedService("com.example.fake", "com.example.fake.Unguarded", permission = null),
                    resolvedService("com.example.other", "com.example.other.Service", permission = "com.example.OTHER"),
                    ResolveInfo(),
                ),
            ),
        )

        assertEquals(
            listOf(ServiceComponentDescriptor("com.example.wear", "com.example.wear.Listener")),
            gateway.queryNotificationListenerServices(userId = 0),
        )
    }

    @Test
    fun refusesToListListenerServicesWhenThePlatformHasNoCompatibleQuery() {
        val gateway = BinderPackageGateway(SyntheticPackageManagerWithoutServiceQuery())

        assertThrows(IllegalStateException::class.java) { gateway.queryNotificationListenerServices(userId = 0) }
    }

    private fun packageInfo(
        name: String,
        uid: Int,
        flags: Int = 0,
        targetSdk: Int = 36,
        permissions: Array<String>? = null,
        sharedUserId: String? = null,
    ): PackageInfo = PackageInfo().apply {
        packageName = name
        requestedPermissions = permissions
        applicationInfo = ApplicationInfo().apply {
            this.uid = uid
            this.flags = flags
            targetSdkVersion = targetSdk
        }
        declareSharedUser(this, sharedUserId)
    }

    @Suppress("DEPRECATION")
    private fun declareSharedUser(info: PackageInfo, sharedUserId: String?) {
        info.sharedUserId = sharedUserId
    }

    private fun resolvedService(
        packageName: String,
        className: String,
        permission: String? = Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE,
    ): ResolveInfo = ResolveInfo().apply {
        serviceInfo = ServiceInfo().apply {
            this.packageName = packageName
            this.name = className
            this.permission = permission
        }
    }
}
