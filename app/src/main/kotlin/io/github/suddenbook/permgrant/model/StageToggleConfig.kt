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
    val hyperOsPermissions: Boolean = true,
    val includeSensitiveHyperOsSwitches: Boolean = true,
    val hyperOsAutostart: Boolean = true,
    val hyperOsGrantRecord: Boolean = true,
    val hyperOsNotificationDisplay: Boolean = true,
    val includeNotificationSounds: Boolean = true,
    val hyperOsNetwork: Boolean = true,
    val hyperOsBattery: Boolean = false,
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
        StageId.HYPEROS_PERMISSIONS -> hyperOsPermissions
        StageId.HYPEROS_AUTOSTART -> hyperOsAutostart
        StageId.HYPEROS_GRANT_RECORD -> hyperOsGrantRecord
        StageId.HYPEROS_NOTIFICATION_DISPLAY -> hyperOsNotificationDisplay
        StageId.HYPEROS_NETWORK -> hyperOsNetwork
        StageId.HYPEROS_BATTERY -> hyperOsBattery
    }

    /** Returns a copy with the given stage switched on or off. */
    fun withStage(stageId: StageId, enabled: Boolean): StageToggleConfig = when (stageId) {
        StageId.RUNTIME_PERMISSIONS -> copy(runtimePermissions = enabled)
        StageId.APP_OPS -> copy(appOps = enabled)
        StageId.NOTIFICATIONS -> copy(notifications = enabled)
        StageId.NOTIFICATION_ACCESS -> copy(notificationAccess = enabled)
        StageId.BACKGROUND_DATA -> copy(backgroundData = enabled)
        StageId.AUTO_REVOKE_HIBERNATION -> copy(autoRevokeHibernation = enabled)
        StageId.RESTRICTED_SETTINGS -> copy(restrictedSettings = enabled)
        StageId.BATTERY_WHITELIST -> copy(batteryWhitelist = enabled)
        StageId.HYPEROS_PERMISSIONS -> copy(hyperOsPermissions = enabled)
        StageId.HYPEROS_AUTOSTART -> copy(hyperOsAutostart = enabled)
        StageId.HYPEROS_GRANT_RECORD -> copy(hyperOsGrantRecord = enabled)
        StageId.HYPEROS_NOTIFICATION_DISPLAY -> copy(hyperOsNotificationDisplay = enabled)
        StageId.HYPEROS_NETWORK -> copy(hyperOsNetwork = enabled)
        StageId.HYPEROS_BATTERY -> copy(hyperOsBattery = enabled)
    }
}
