package io.github.suddenbook.permgrant.root.binder

import android.content.Intent
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.binder.common.unwrapParceledListSlice
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * Adaptive Binder adapter over SystemServer IPackageManager ("package") for API 33-37+.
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

    private val getPackagesForUidMethod = ReflectionMethodResolver.findMethodOrNull(
        packageManagerService.javaClass,
        "getPackagesForUid",
        Int::class.javaPrimitiveType!!,
    ) ?: error("IPackageManager.getPackagesForUid(int) not found")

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

    /**
     * Queries all installed packages with GET_PERMISSIONS metadata for a specific Android user.
     *
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Installed package snapshots for the requested user (shape: [N] InstalledAppDescriptor, units: packages).
     */
    override fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor> {
        val slice = when {
            getInstalledLongMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                getInstalledLongMethod,
                packageManagerService,
                PermissionFlagConstants.GET_PERMISSIONS_FLAG,
                userId,
            )
            getInstalledIntMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                getInstalledIntMethod,
                packageManagerService,
                PermissionFlagConstants.GET_PERMISSIONS_FLAG.toInt(),
                userId,
            )
            else -> error("No compatible IPackageManager.getInstalledPackages overload found")
        }

        val rawPackages = unwrapParceledListSlice(slice)
        val result = ArrayList<InstalledAppDescriptor>(rawPackages.size)
        for (packageInfo in rawPackages) {
            val clazz = packageInfo.javaClass
            val packageName = clazz.getField("packageName").get(packageInfo) as? String ?: continue
            val appInfo = clazz.getField("applicationInfo").get(packageInfo) ?: continue
            val appInfoClass = appInfo.javaClass
            val uid = appInfoClass.getField("uid").getInt(appInfo)
            val flags = appInfoClass.getField("flags").getInt(appInfo)
            val isSystemApp = (flags and PermissionFlagConstants.FLAG_SYSTEM) != 0
            val isPersistent = (flags and PermissionFlagConstants.FLAG_PERSISTENT) != 0
            val targetSdk = appInfoClass.getField("targetSdkVersion").getInt(appInfo)
            @Suppress("UNCHECKED_CAST")
            val requested = (clazz.getField("requestedPermissions").get(packageInfo) as? Array<String>)
                ?.toList()
                .orEmpty()
            result.add(
                InstalledAppDescriptor(
                    packageName = packageName,
                    userId = userId,
                    uid = uid,
                    isSystemApp = isSystemApp,
                    targetSdkVersion = targetSdk,
                    requestedPermissions = requested,
                    isPersistent = isPersistent,
                ),
            )
        }
        return result
    }

    /**
     * Checks a package's runtime or install permission status via IPackageManager.checkPermission.
     *
     * @param permissionName Fully qualified Android permission identifier (shape: scalar String, units: permission name).
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return 0 when granted or -1 when denied (shape: scalar Int, units: permission check code).
     */
    override fun checkPermission(permissionName: String, packageName: String, userId: Int): Int =
        ReflectionMethodResolver.invokeUnwrapped(
            checkPermissionMethod,
            packageManagerService,
            permissionName,
            packageName,
            userId,
        ) as Int

    /**
     * Lists all packages sharing a given multi-user Linux UID.
     *
     * @param uid Effective Android Linux UID (shape: scalar Int, units: Android UID).
     * @return Package names mapped to the UID (shape: [K] Strings, units: package names).
     */
    override fun getPackagesForUid(uid: Int): List<String> {
        @Suppress("UNCHECKED_CAST")
        val packages = ReflectionMethodResolver.invokeUnwrapped(
            getPackagesForUidMethod,
            packageManagerService,
            uid,
        ) as? Array<String>
        return packages?.toList().orEmpty()
    }

    /**
     * Queries installed NotificationListenerService components for one user profile.
     *
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Discovered NotificationListenerService component descriptors (shape: [M] ServiceComponentDescriptor, units: service components).
     */
    override fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor> {
        val intent = Intent(PermissionFlagConstants.ACTION_NOTIFICATION_LISTENER_SERVICE)
        // MATCH_DIRECT_BOOT_AWARE (0x80000) | MATCH_DIRECT_BOOT_UNAWARE (0x40000)
        val flags = 0x000C0000L
        val slice = when {
            queryIntentServicesLongMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                queryIntentServicesLongMethod,
                packageManagerService,
                intent,
                null,
                flags,
                userId,
            )
            queryIntentServicesIntMethod != null -> ReflectionMethodResolver.invokeUnwrapped(
                queryIntentServicesIntMethod,
                packageManagerService,
                intent,
                null,
                flags.toInt(),
                userId,
            )
            else -> return emptyList()
        }

        val resolved = unwrapParceledListSlice(slice)
        val components = ArrayList<ServiceComponentDescriptor>(resolved.size)
        for (resolveInfo in resolved) {
            val serviceInfo = runCatching {
                resolveInfo.javaClass.getField("serviceInfo").get(resolveInfo)
            }.getOrNull() ?: continue
            val servicePermission = runCatching {
                serviceInfo.javaClass.getField("permission").get(serviceInfo) as? String
            }.getOrNull()
            if (servicePermission != PermissionFlagConstants.PERMISSION_BIND_NOTIFICATION_LISTENER_SERVICE) {
                continue
            }
            val pkg = runCatching {
                serviceInfo.javaClass.getField("packageName").get(serviceInfo) as? String
            }.getOrNull() ?: continue
            val cls = runCatching {
                serviceInfo.javaClass.getField("name").get(serviceInfo) as? String
            }.getOrNull() ?: continue
            components.add(ServiceComponentDescriptor(packageName = pkg, className = cls))
        }
        return components.distinct()
    }
}
