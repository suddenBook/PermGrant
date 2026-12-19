package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Stores enabled flags for every permission stage and the AppOps safety tiers. */
@Serializable
data class StageToggleConfig(
    val runtimePermissions: Boolean = true,
    val appOps: Boolean = true,
    val includeUndeclaredAppOps: Boolean = true,
    val includeHazardousAppOps: Boolean = false,
    val notifications: Boolean = true,
    val notificationAccess: Boolean = true,
    val backgroundData: Boolean = true,
    val autoRevokeHibernation: Boolean = true,
    val restrictedSettings: Boolean = true,
    val batteryWhitelist: Boolean = false,
) {
    /** Checks whether the given stage is enabled in this toggle configuration. */
    fun isStageEnabled(stageId: StageId): Boolean = when (stageId) {
        StageId.RUNTIME_PERMISSIONS -> runtimePermissions
        StageId.APP_OPS -> appOps
        StageId.NOTIFICATIONS -> notifications
        StageId.NOTIFICATION_ACCESS -> notificationAccess
        StageId.BACKGROUND_DATA -> backgroundData
        StageId.AUTO_REVOKE_HIBERNATION -> autoRevokeHibernation
        StageId.RESTRICTED_SETTINGS -> restrictedSettings
        StageId.BATTERY_WHITELIST -> batteryWhitelist
    }
}
