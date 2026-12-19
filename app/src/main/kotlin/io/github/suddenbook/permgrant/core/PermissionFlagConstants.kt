package io.github.suddenbook.permgrant.core

/**
 * Defines shared Android permission, AppOps, and network policy bitmask constants across API 33-37+.
 */
object PermissionFlagConstants {
    /** AppOps mode allowing an operation immediately. */
    const val MODE_ALLOWED: Int = 0

    /** AppOps mode silently ignoring an operation. */
    const val MODE_IGNORED: Int = 1

    /** AppOps mode throwing SecurityException on an operation. */
    const val MODE_ERRORED: Int = 2

    /** AppOps mode deferring to default policy or package mode. */
    const val MODE_DEFAULT: Int = 3

    /** AppOps mode permitting an operation only while foregrounded. */
    const val MODE_FOREGROUND: Int = 4

    /** PackageManager permission protection mask extracting base level. */
    const val PROTECTION_MASK_BASE: Int = 0xF

    /** PackageManager.PROTECTION_DANGEROUS base protection level. */
    const val PROTECTION_DANGEROUS: Int = 1

    /** PackageManager.PERMISSION_GRANTED return code. */
    const val PERMISSION_GRANTED: Int = 0

    /** PackageManager.GET_PERMISSIONS package query flag. */
    const val GET_PERMISSIONS_FLAG: Long = 4096L

    /** ApplicationInfo.FLAG_SYSTEM bitmask. */
    const val FLAG_SYSTEM: Int = 0x1

    /** ApplicationInfo.FLAG_PERSISTENT bitmask identifying critical resident OS processes. */
    const val FLAG_PERSISTENT: Int = 0x8

    /** Permission flag blocking further runtime prompt retries. */
    const val FLAG_PERMISSION_USER_FIXED: Int = 0x2

    /** Permission flag marking enterprise/device policy lock. */
    const val FLAG_PERMISSION_POLICY_FIXED: Int = 0x4

    /** Permission flag marking pre-runtime compatibility revocation. */
    const val FLAG_PERMISSION_REVOKED_COMPAT: Int = 0x8

    /** Permission flag marking immutable system-owned grant/revoke. */
    const val FLAG_PERMISSION_SYSTEM_FIXED: Int = 0x10

    /** Permission flag requiring legacy review before execution. */
    const val FLAG_PERMISSION_REVIEW_REQUIRED: Int = 0x40

    /** Permission flag revoking a grant when next requested. */
    const val FLAG_PERMISSION_REVOKE_WHEN_REQUESTED: Int = 0x80

    /** Permission flag marking temporary single-session grant. */
    const val FLAG_PERMISSION_ONE_TIME: Int = 0x10000

    /** Permission flag marking unused-app auto-revocation. */
    const val FLAG_PERMISSION_AUTO_REVOKED: Int = 0x20000

    /** Composite bitmask of transient or blocking flags cleared after granting. */
    const val CLEAR_BLOCKING_FLAGS: Int =
        FLAG_PERMISSION_USER_FIXED or
            FLAG_PERMISSION_REVOKED_COMPAT or
            FLAG_PERMISSION_REVIEW_REQUIRED or
            FLAG_PERMISSION_REVOKE_WHEN_REQUESTED or
            FLAG_PERMISSION_ONE_TIME or
            FLAG_PERMISSION_AUTO_REVOKED

    /** Composite bitmask of immutable system or policy permission locks. */
    const val FIXED_PERMISSION_FLAGS: Int =
        FLAG_PERMISSION_SYSTEM_FIXED or FLAG_PERMISSION_POLICY_FIXED

    /** PackageManager.FLAG_PERMISSION_WHITELIST_SYSTEM for restricted permissions. */
    const val FLAG_PERMISSION_WHITELIST_SYSTEM: Int = 0x1

    /** PackageManager.FLAG_PERMISSION_WHITELIST_INSTALLER for restricted permissions. */
    const val FLAG_PERMISSION_WHITELIST_INSTALLER: Int = 0x2

    /** NetworkPolicyManager.POLICY_REJECT_METERED_BACKGROUND bitmask. */
    const val NETWORK_POLICY_REJECT_METERED_BACKGROUND: Int = 0x1

    /** NetworkPolicyManager.POLICY_ALLOW_METERED_BACKGROUND bitmask. */
    const val NETWORK_POLICY_ALLOW_METERED_BACKGROUND: Int = 0x4

    /** VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT for API 35+. */
    const val PERSISTENT_DEVICE_ID_DEFAULT: String = "default:0"

    /** Context.DEVICE_ID_DEFAULT for API 34. */
    const val DEVICE_ID_DEFAULT: Int = 0

    /** Standard Android runtime permission governing notifications on API 33+. */
    const val PERMISSION_POST_NOTIFICATIONS: String = "android.permission.POST_NOTIFICATIONS"

    /** Android permission governing Do Not Disturb / Notification Policy access. */
    const val PERMISSION_ACCESS_NOTIFICATION_POLICY: String = "android.permission.ACCESS_NOTIFICATION_POLICY"

    /** Android service action implemented by NotificationListenerService components. */
    const val ACTION_NOTIFICATION_LISTENER_SERVICE: String =
        "android.service.notification.NotificationListenerService"

    /** Required service permission guarding genuine NotificationListenerService components. */
    const val PERMISSION_BIND_NOTIFICATION_LISTENER_SERVICE: String =
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"

    /** Sentinel setting identifier probed against Enhanced Confirmation Mode. */
    const val ECM_PROBE_SETTING_ACCESSIBILITY: String = "android:bind_accessibility_service"

    /** Maximum diagnostic failure lines retained per user per stage. */
    const val MAX_ERROR_SAMPLES_PER_USER: Int = 30

    /** Default subprocess timeout protecting root shell fallback helpers from hangs. */
    const val PROCESS_TIMEOUT_SECONDS: Long = 15L
}
