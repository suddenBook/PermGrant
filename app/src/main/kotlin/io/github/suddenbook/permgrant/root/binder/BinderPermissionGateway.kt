package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Cross-version adaptive Binder adapter over IPermissionManager ("permissionmgr") for API 33-37+.
 *
 * Automatically resolves device-ID parameter drift across API 33 (omitted), API 34 (int deviceId),
 * and API 35-37+ (String persistentDeviceId).
 */
class BinderPermissionGateway(
    private val permissionManagerService: Any = BinderServiceLookup.requireService(
        serviceName = "permissionmgr",
        interfaceClassName = "android.permission.IPermissionManager",
    ),
) : PermissionGateway {
    private val persistentDeviceId: String = resolvePersistentDeviceIdDefault()
    private val dangerousCache = ConcurrentHashMap<String, Boolean>()

    private val getPermissionInfoMethod: Method = ReflectionMethodResolver.findMethodOrNull(
        permissionManagerService.javaClass,
        "getPermissionInfo",
        String::class.java,
        String::class.java,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IPermissionManager.getPermissionInfo not found")

    private val addAllowlistMethod: Method = ReflectionMethodResolver.findMethodOrNull(
        permissionManagerService.javaClass,
        "addAllowlistedRestrictedPermission",
        String::class.java,
        String::class.java,
        Int::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IPermissionManager.addAllowlistedRestrictedPermission not found")

    private val isAutoRevokeExemptedMethod: Method = ReflectionMethodResolver.findMethodOrNull(
        permissionManagerService.javaClass,
        "isAutoRevokeExempted",
        String::class.java,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IPermissionManager.isAutoRevokeExempted not found")

    private val setAutoRevokeExemptedMethod: Method = ReflectionMethodResolver.findMethodOrNull(
        permissionManagerService.javaClass,
        "setAutoRevokeExempted",
        String::class.java,
        Boolean::class.javaPrimitiveType!!,
        Int::class.javaPrimitiveType!!,
    ) ?: error("IPermissionManager.setAutoRevokeExempted not found")

    private val grantAdapter = resolveFourOrThreeArgAdapter(permissionManagerService.javaClass, "grantRuntimePermission")
    private val getFlagsAdapter = resolveFourOrThreeArgAdapter(permissionManagerService.javaClass, "getPermissionFlags")
    private val updateFlagsAdapter = resolveUpdateFlagsAdapter(permissionManagerService.javaClass)

    /**
     * Checks and caches whether a permission has base protection level PROTECTION_DANGEROUS.
     *
     * @param permissionName Fully qualified Android permission name (shape: scalar String, units: permission identifier).
     * @return True if base protection level equals PROTECTION_DANGEROUS (shape: scalar Boolean, units: flag).
     */
    override fun isDangerousPermission(permissionName: String): Boolean =
        dangerousCache.computeIfAbsent(permissionName) { perm ->
            runCatching {
                val info = ReflectionMethodResolver.invokeUnwrapped(
                    getPermissionInfoMethod,
                    permissionManagerService,
                    perm,
                    "android",
                    0,
                ) ?: return@runCatching false
                val protectionLevel = info.javaClass.getField("protectionLevel").getInt(info)
                (protectionLevel and PermissionFlagConstants.PROTECTION_MASK_BASE) ==
                    PermissionFlagConstants.PROTECTION_DANGEROUS
            }.getOrDefault(false)
        }

    /**
     * Grants a dangerous runtime permission to a package using the version-matched AIDL overload.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Dangerous permission to grant (shape: scalar String, units: permission identifier).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     */
    override fun grantRuntimePermission(packageName: String, permissionName: String, userId: Int) {
        grantAdapter.invoke(permissionManagerService, packageName, permissionName, userId, persistentDeviceId)
    }

    /**
     * Reads current permission flags for a package permission via the version-matched AIDL overload.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Permission identifier (shape: scalar String, units: permission identifier).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Current FLAG_PERMISSION_* bitmask (shape: scalar Int, units: bitmask).
     */
    override fun getPermissionFlags(packageName: String, permissionName: String, userId: Int): Int =
        getFlagsAdapter.invoke(permissionManagerService, packageName, permissionName, userId, persistentDeviceId) as Int

    /**
     * Updates masked permission flags for a package permission via the version-matched AIDL overload.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Permission identifier (shape: scalar String, units: permission identifier).
     * @param flagMask Bitmask selecting which flags to modify (shape: scalar Int, units: bitmask).
     * @param flagValues New values for the selected flag bits (shape: scalar Int, units: bitmask).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     */
    override fun updatePermissionFlags(
        packageName: String,
        permissionName: String,
        flagMask: Int,
        flagValues: Int,
        userId: Int,
    ) {
        updateFlagsAdapter.invoke(
            permissionManagerService,
            packageName,
            permissionName,
            flagMask,
            flagValues,
            userId,
            persistentDeviceId,
        )
    }

    /**
     * Allowlists a hard- or soft-restricted runtime permission for a package.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Restricted permission identifier (shape: scalar String, units: permission identifier).
     * @param whitelistFlags PackageManager.FLAG_PERMISSION_WHITELIST_* mask (shape: scalar Int, units: bitmask).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when allowlisting succeeded (shape: scalar Boolean, units: flag).
     */
    override fun addAllowlistedRestrictedPermission(
        packageName: String,
        permissionName: String,
        whitelistFlags: Int,
        userId: Int,
    ): Boolean = ReflectionMethodResolver.invokeUnwrapped(
        addAllowlistMethod,
        permissionManagerService,
        packageName,
        permissionName,
        whitelistFlags,
        userId,
    ) as Boolean

    /**
     * Checks whether a package is exempted from unused-app auto-revocation.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when auto-revoke exemption is active (shape: scalar Boolean, units: flag).
     */
    override fun isAutoRevokeExempted(packageName: String, userId: Int): Boolean =
        ReflectionMethodResolver.invokeUnwrapped(
            isAutoRevokeExemptedMethod,
            permissionManagerService,
            packageName,
            userId,
        ) as Boolean

    /**
     * Sets auto-revoke exemption for a package in a user profile.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param exempted True to exempt the package from auto-revoke (shape: scalar Boolean, units: flag).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when the change was accepted (shape: scalar Boolean, units: flag).
     */
    override fun setAutoRevokeExempted(packageName: String, exempted: Boolean, userId: Int): Boolean =
        ReflectionMethodResolver.invokeUnwrapped(
            setAutoRevokeExemptedMethod,
            permissionManagerService,
            packageName,
            exempted,
            userId,
        ) as Boolean

    private sealed interface DeviceAwarePermissionCall {
        fun invoke(target: Any, pkg: String, perm: String, userId: Int, persistentDeviceId: String): Any?

        class PersistentDeviceId(private val method: Method) : DeviceAwarePermissionCall {
            override fun invoke(target: Any, pkg: String, perm: String, userId: Int, persistentDeviceId: String): Any? =
                ReflectionMethodResolver.invokeUnwrapped(method, target, pkg, perm, persistentDeviceId, userId)
        }

        class IntDeviceId(private val method: Method) : DeviceAwarePermissionCall {
            override fun invoke(target: Any, pkg: String, perm: String, userId: Int, persistentDeviceId: String): Any? =
                ReflectionMethodResolver.invokeUnwrapped(
                    method,
                    target,
                    pkg,
                    perm,
                    PermissionFlagConstants.DEVICE_ID_DEFAULT,
                    userId,
                )
        }

        class LegacyNoDeviceId(private val method: Method) : DeviceAwarePermissionCall {
            override fun invoke(target: Any, pkg: String, perm: String, userId: Int, persistentDeviceId: String): Any? =
                ReflectionMethodResolver.invokeUnwrapped(method, target, pkg, perm, userId)
        }
    }

    private sealed interface DeviceAwareUpdateFlagsCall {
        fun invoke(
            target: Any,
            pkg: String,
            perm: String,
            flagMask: Int,
            flagValues: Int,
            userId: Int,
            persistentDeviceId: String,
        )

        class PersistentDeviceId(private val method: Method) : DeviceAwareUpdateFlagsCall {
            override fun invoke(
                target: Any,
                pkg: String,
                perm: String,
                flagMask: Int,
                flagValues: Int,
                userId: Int,
                persistentDeviceId: String,
            ) {
                ReflectionMethodResolver.invokeUnwrapped(
                    method,
                    target,
                    pkg,
                    perm,
                    flagMask,
                    flagValues,
                    false,
                    persistentDeviceId,
                    userId,
                )
            }
        }

        class IntDeviceId(private val method: Method) : DeviceAwareUpdateFlagsCall {
            override fun invoke(
                target: Any,
                pkg: String,
                perm: String,
                flagMask: Int,
                flagValues: Int,
                userId: Int,
                persistentDeviceId: String,
            ) {
                ReflectionMethodResolver.invokeUnwrapped(
                    method,
                    target,
                    pkg,
                    perm,
                    flagMask,
                    flagValues,
                    false,
                    PermissionFlagConstants.DEVICE_ID_DEFAULT,
                    userId,
                )
            }
        }

        class LegacyNoDeviceId(private val method: Method) : DeviceAwareUpdateFlagsCall {
            override fun invoke(
                target: Any,
                pkg: String,
                perm: String,
                flagMask: Int,
                flagValues: Int,
                userId: Int,
                persistentDeviceId: String,
            ) {
                ReflectionMethodResolver.invokeUnwrapped(
                    method,
                    target,
                    pkg,
                    perm,
                    flagMask,
                    flagValues,
                    false,
                    userId,
                )
            }
        }
    }

    companion object {
        private fun resolvePersistentDeviceIdDefault(): String = runCatching {
            val vdm = Class.forName("android.companion.virtual.VirtualDeviceManager")
            vdm.getField("PERSISTENT_DEVICE_ID_DEFAULT").get(null) as? String
        }.getOrNull() ?: PermissionFlagConstants.PERSISTENT_DEVICE_ID_DEFAULT

        private fun resolveFourOrThreeArgAdapter(
            clazz: Class<*>,
            methodName: String,
        ): DeviceAwarePermissionCall {
            val intType = Int::class.javaPrimitiveType!!
            ReflectionMethodResolver.findMethodOrNull(
                clazz,
                methodName,
                String::class.java,
                String::class.java,
                String::class.java,
                intType,
            )?.let { return DeviceAwarePermissionCall.PersistentDeviceId(it) }

            ReflectionMethodResolver.findMethodOrNull(
                clazz,
                methodName,
                String::class.java,
                String::class.java,
                intType,
                intType,
            )?.let { return DeviceAwarePermissionCall.IntDeviceId(it) }

            ReflectionMethodResolver.findMethodOrNull(
                clazz,
                methodName,
                String::class.java,
                String::class.java,
                intType,
            )?.let { return DeviceAwarePermissionCall.LegacyNoDeviceId(it) }

            error("No compatible IPermissionManager.$methodName overload found on ${clazz.name}")
        }

        private fun resolveUpdateFlagsAdapter(clazz: Class<*>): DeviceAwareUpdateFlagsCall {
            val intType = Int::class.javaPrimitiveType!!
            val boolType = Boolean::class.javaPrimitiveType!!

            ReflectionMethodResolver.findMethodOrNull(
                clazz,
                "updatePermissionFlags",
                String::class.java,
                String::class.java,
                intType,
                intType,
                boolType,
                String::class.java,
                intType,
            )?.let { return DeviceAwareUpdateFlagsCall.PersistentDeviceId(it) }

            ReflectionMethodResolver.findMethodOrNull(
                clazz,
                "updatePermissionFlags",
                String::class.java,
                String::class.java,
                intType,
                intType,
                boolType,
                intType,
                intType,
            )?.let { return DeviceAwareUpdateFlagsCall.IntDeviceId(it) }

            ReflectionMethodResolver.findMethodOrNull(
                clazz,
                "updatePermissionFlags",
                String::class.java,
                String::class.java,
                intType,
                intType,
                boolType,
                intType,
            )?.let { return DeviceAwareUpdateFlagsCall.LegacyNoDeviceId(it) }

            error("No compatible IPermissionManager.updatePermissionFlags overload found on ${clazz.name}")
        }
    }
}
