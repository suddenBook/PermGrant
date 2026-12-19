package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over SystemServer IPermissionManager for runtime permissions, flags, allowlists, and auto-revoke.
 */
interface PermissionGateway {
    /** Determines whether a permission's base protection level is PROTECTION_DANGEROUS; a failed lookup throws. */
    fun isDangerousPermission(permissionName: String): Boolean

    /** Grants a runtime permission to a package for a given user profile. */
    fun grantRuntimePermission(packageName: String, permissionName: String, userId: Int)

    /** Reads the current PackageManager.FLAG_PERMISSION_* bitmask for a package permission. */
    fun getPermissionFlags(packageName: String, permissionName: String, userId: Int): Int

    /** Updates selected permission flags for a package permission. */
    fun updatePermissionFlags(
        packageName: String,
        permissionName: String,
        flagMask: Int,
        flagValues: Int,
        userId: Int,
    )

    /** Adds a restricted runtime permission to the package's allowlist so granting can proceed. */
    fun addAllowlistedRestrictedPermission(
        packageName: String,
        permissionName: String,
        whitelistFlags: Int,
        userId: Int,
    ): Boolean

    /** Checks whether a package is exempted from automatic unused-app permission revocation. */
    fun isAutoRevokeExempted(packageName: String, userId: Int): Boolean

    /** Sets whether a package is exempted from automatic unused-app permission revocation. */
    fun setAutoRevokeExempted(packageName: String, exempted: Boolean, userId: Int): Boolean
}
