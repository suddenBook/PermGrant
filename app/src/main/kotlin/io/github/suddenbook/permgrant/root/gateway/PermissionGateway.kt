package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over SystemServer IPermissionManager for runtime permissions, flags, allowlists, and auto-revoke.
 */
interface PermissionGateway {
    /**
     * Determines whether a permission's base protection level is PROTECTION_DANGEROUS.
     *
     * @param permissionName Fully qualified Android permission identifier (shape: scalar String, units: permission name).
     * @return True when the permission is runtime-dangerous (shape: scalar Boolean, units: flag).
     */
    fun isDangerousPermission(permissionName: String): Boolean

    /**
     * Grants a runtime permission to a package for a given user profile.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Dangerous permission to grant (shape: scalar String, units: permission name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     */
    fun grantRuntimePermission(packageName: String, permissionName: String, userId: Int)

    /**
     * Reads the current PackageManager.FLAG_PERMISSION_* bitmask for a package permission.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Permission identifier (shape: scalar String, units: permission name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Current permission flags bitmask (shape: scalar Int, units: bitmask).
     */
    fun getPermissionFlags(packageName: String, permissionName: String, userId: Int): Int

    /**
     * Updates selected permission flags for a package permission.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Permission identifier (shape: scalar String, units: permission name).
     * @param flagMask Bitmask of flags to modify (shape: scalar Int, units: bitmask).
     * @param flagValues Target bit values for masked flags (shape: scalar Int, units: bitmask).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     */
    fun updatePermissionFlags(
        packageName: String,
        permissionName: String,
        flagMask: Int,
        flagValues: Int,
        userId: Int,
    )

    /**
     * Adds a restricted runtime permission to the package's allowlist so granting can proceed.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param permissionName Restricted permission name (shape: scalar String, units: permission name).
     * @param whitelistFlags PackageManager.FLAG_PERMISSION_WHITELIST_* bitmask (shape: scalar Int, units: bitmask).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when the allowlist entry was added or already present (shape: scalar Boolean, units: flag).
     */
    fun addAllowlistedRestrictedPermission(
        packageName: String,
        permissionName: String,
        whitelistFlags: Int,
        userId: Int,
    ): Boolean

    /**
     * Checks whether a package is exempted from automatic unused-app permission revocation.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when the package is exempt from auto-revoke (shape: scalar Boolean, units: flag).
     */
    fun isAutoRevokeExempted(packageName: String, userId: Int): Boolean

    /**
     * Sets whether a package is exempted from automatic unused-app permission revocation.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param exempted Desired exemption state (shape: scalar Boolean, units: flag).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when the system accepted the state change (shape: scalar Boolean, units: flag).
     */
    fun setAutoRevokeExempted(packageName: String, exempted: Boolean, userId: Int): Boolean
}
