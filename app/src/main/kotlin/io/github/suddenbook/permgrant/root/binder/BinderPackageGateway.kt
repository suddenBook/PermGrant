package io.github.suddenbook.permgrant.root.binder

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.service.notification.NotificationListenerService
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.binder.common.unwrapParceledListSlice
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * Adaptive Binder adapter over SystemServer IPackageManager ("package") for API 33-37+.
 *
 * Only the Binder methods are reflected; the parcelables they return are public SDK classes and are read as such.
 */
class BinderPackageGateway(
    private val packageManagerService: Any = BinderServiceLookup.requireService(
        serviceName = "package",
        interfaceClassName = "android.content.pm.IPackageManager",
    ),
) : PackageGateway {
    private val getInstalledLongMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "getInstalledPackages",
        Long::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    )

    private val getInstalledIntMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "getInstalledPackages",
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    )

    private val checkPermissionMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "checkPermission",
        String::class.java,
        String::class.java,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IPackageManager.checkPermission(String, String, int) not found")

    private val queryIntentServicesLongMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "queryIntentServices",
        Intent::class.java,
        String::class.java,
        Long::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    )

    private val queryIntentServicesIntMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "queryIntentServices",
        Intent::class.java,
        String::class.java,
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    )

    private val queryIntentActivitiesMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "queryIntentActivities",
        Intent::class.java,
        String::class.java,
        Long::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    )

    private val getApplicationInfoMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "getApplicationInfo",
        String::class.java,
        Long::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    )

    /** Queries all installed packages with GET_PERMISSIONS metadata for a specific Android user. */
    override fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor> {
        val slice = when {
            getInstalledLongMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                getInstalledLongMethod,
                packageManagerService,
                PackageManager.GET_PERMISSIONS.toLong(),
                userId,
            )
            getInstalledIntMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                getInstalledIntMethod,
                packageManagerService,
                PackageManager.GET_PERMISSIONS,
                userId,
            )
            else -> error("No compatible IPackageManager.getInstalledPackages overload found")
        }

        val packages = unwrapParceledListSlice(slice).filterIsInstance<PackageInfo>()
        val packagesPerUid = HashMap<Int, Int>()
        for (info in packages) {
            val uid = info.applicationInfo?.uid ?: continue
            packagesPerUid[uid] = (packagesPerUid[uid] ?: 0) + 1
        }

        val result = ArrayList<InstalledAppDescriptor>(packages.size)
        for (info in packages) {
            val appInfo = info.applicationInfo ?: continue
            result.add(
                InstalledAppDescriptor(
                    packageName = info.packageName,
                    userId = userId,
                    uid = appInfo.uid,
                    isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    targetSdkVersion = appInfo.targetSdkVersion,
                    requestedPermissions = info.requestedPermissions?.toList().orEmpty(),
                    isPersistent = (appInfo.flags and ApplicationInfo.FLAG_PERSISTENT) != 0,
                    hasDedicatedUid = declaredSharedUserId(info) == null && packagesPerUid[appInfo.uid] == 1,
                ),
            )
        }
        return result
    }

    /** Checks a package's runtime or install permission status via IPackageManager.checkPermission. */
    override fun checkPermission(permissionName: String, packageName: String, userId: Int): Int =
        ReflectionMethodResolver.invokeUnwrapped(
            checkPermissionMethod,
            packageManagerService,
            permissionName,
            packageName,
            userId,
        ) as Int

    /** Queries installed NotificationListenerService components for one user profile. */
    override fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor> {
        val intent = Intent(NotificationListenerService.SERVICE_INTERFACE)
        val flags = PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE
        val slice = when {
            queryIntentServicesLongMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                queryIntentServicesLongMethod,
                packageManagerService,
                intent,
                null,
                flags.toLong(),
                userId,
            )
            queryIntentServicesIntMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                queryIntentServicesIntMethod,
                packageManagerService,
                intent,
                null,
                flags,
                userId,
            )
            else -> error("No compatible IPackageManager.queryIntentServices overload found")
        }

        val components = LinkedHashSet<ServiceComponentDescriptor>()
        for (resolved in unwrapParceledListSlice(slice)) {
            val service = (resolved as? ResolveInfo)?.serviceInfo ?: continue
            if (service.permission != Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE) continue
            val packageName = service.packageName ?: continue
            val className = service.name ?: continue
            components.add(ServiceComponentDescriptor(packageName = packageName, className = className))
        }
        return components.toList()
    }

    /** Queries the two kinds of front door the platform builds a launch intent from, for all packages at once. */
    override fun queryLaunchablePackages(userId: Int): Set<String> {
        val method = queryIntentActivitiesMethod ?: error("IPackageManager.queryIntentActivities not found")
        val packageNames = HashSet<String>()
        for (category in listOf(Intent.CATEGORY_INFO, Intent.CATEGORY_LAUNCHER)) {
            val slice = ReflectionMethodResolver.invokeUnwrapped(
                method,
                packageManagerService,
                Intent(Intent.ACTION_MAIN).addCategory(category),
                null,
                0L,
                userId,
            )
            unwrapParceledListSlice(slice)
                .mapNotNullTo(packageNames) { resolved -> (resolved as? ResolveInfo)?.activityInfo?.packageName }
        }
        return packageNames
    }

    override fun readManifestFlags(packageName: String, flagNames: Set<String>, userId: Int): Set<String> {
        val metaData = applicationMetaData(packageName, userId) ?: return emptySet()
        return flagNames.filterTo(HashSet()) { name -> metaData.getBoolean(name) }
    }

    override fun declaresMetaData(packageName: String, name: String, userId: Int): Boolean =
        applicationMetaData(packageName, userId)?.containsKey(name) == true

    /** Reads the application meta-data of a package; a package that is not installed has none. */
    private fun applicationMetaData(packageName: String, userId: Int): Bundle? {
        val method = getApplicationInfoMethod ?: error("IPackageManager.getApplicationInfo not found")
        val info = ReflectionMethodResolver.invokeUnwrapped(
            method,
            packageManagerService,
            packageName,
            PackageManager.GET_META_DATA.toLong(),
            userId,
        ) as ApplicationInfo?
        return info?.metaData
    }

    /** Reads the shared user a package declares; the SDK offers no other public way to learn it. */
    @Suppress("DEPRECATION")
    private fun declaredSharedUserId(info: PackageInfo): String? = info.sharedUserId
}
