package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Stores enabled flags for every permission stage and the AppOps safety tiers.
 *
 * @property runtimePermissions Enables Stage 1 runtime permission granting (shape: scalar Boolean, units: flag).
 * @property appOps Enables Stage 2 AppOps granting (shape: scalar Boolean, units: flag).
 * @property includeUndeclaredAppOps Grants safe non-declared special and non-permission AppOps during Stage 2 (shape: scalar Boolean, units: flag).
 * @property includeHazardousAppOps Opt-in override allowing stability/security-sensitive AppOps during Stage 2 (shape: scalar Boolean, units: flag).
 * @property notifications Enables Stage 3 notification posting access (shape: scalar Boolean, units: flag).
 * @property notificationAccess Enables Stage 4 NotificationListenerService and DND access (shape: scalar Boolean, units: flag).
 * @property backgroundData Enables Stage 5 unrestricted metered background data and background execution (shape: scalar Boolean, units: flag).
 * @property autoRevokeHibernation Enables Stage 6 auto-revoke exemption and un-hibernation (shape: scalar Boolean, units: flag).
 * @property restrictedSettings Enables Stage 7 Enhanced Confirmation Mode and Restricted Settings unlock (shape: scalar Boolean, units: flag).
 * @property batteryWhitelist Enables Stage 8 permanent DeviceIdle Doze whitelist (shape: scalar Boolean, units: flag).
 */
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
    /**
     * Checks whether the given stage is enabled in this toggle configuration.
     *
     * @param stageId Identifier of the stage to query (shape: scalar StageId, units: enum identifier).
     * @return True when the stage should execute (shape: scalar Boolean, units: flag).
     */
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
