package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Identifies each modular permission-configuration stage executed by the root engine.
 */
@Serializable
enum class StageId(
    val displayName: String,
    private val summary: String,
    /** Takes the place of the summary on HyperOS, where a stage may not achieve what it does elsewhere. */
    private val summaryOnHyperOs: String = summary,
    /** True for a stage that works on HyperOS's own permission layer and has nothing to do anywhere else. */
    val isHyperOsOnly: Boolean = false,
) {
    RUNTIME_PERMISSIONS(
        displayName = "Runtime permissions",
        summary = "Declared dangerous permissions, restricted allowlisting, and flag cleanup",
    ),
    APP_OPS(
        displayName = "AppOps",
        summary = "Declared special access (All Files, Usage Data, Overlays, Exact Alarms) and permission-less ops",
    ),
    NOTIFICATIONS(
        displayName = "Notifications",
        summary = "Enable notifications for apps that declare them or target Android 12 and older",
    ),
    NOTIFICATION_ACCESS(
        displayName = "Notification & DND access",
        summary = "NotificationListenerService components and Do Not Disturb policy access",
    ),
    BACKGROUND_DATA(
        displayName = "Background data & execution",
        summary = "Unrestricted metered background data and RUN_IN_BACKGROUND ops",
    ),
    AUTO_REVOKE_HIBERNATION(
        displayName = "Auto-revoke & hibernation",
        summary = "Disable Manage app if unused, un-hibernate, and exempt from hibernation",
    ),
    RESTRICTED_SETTINGS(
        displayName = "Restricted settings & ECM",
        summary = "Clear Android 15+ Enhanced Confirmation restrictions and AppOp 119",
    ),
    BATTERY_WHITELIST(
        displayName = "Battery / Doze whitelist",
        summary = "Permanent DeviceIdle power-save allowlist and power-restriction exemption",
        summaryOnHyperOs = "DeviceIdle power-save allowlist and power-restriction exemption. HyperOS keeps only apps " +
            "with \"No restrictions\" there for good",
    ),
    HYPEROS_PERMISSIONS(
        displayName = "HyperOS permissions",
        summary = "Opening windows from the background, lock screen, app list, shortcuts, hidden folders and real " +
            "instead of blank data",
        isHyperOsOnly = true,
    ),
    HYPEROS_AUTOSTART(
        displayName = "Autostart",
        summary = "Start at boot, for push messages and for jobs. Some China builds turn it off again for apps not " +
            "opened in 30 days, or never",
        isHyperOsOnly = true,
    ),
    HYPEROS_GRANT_RECORD(
        displayName = "Make grants last",
        summary = "Records what is allowed as your own choice. Otherwise HyperOS may take it back at an app update " +
            "or a restart",
        isHyperOsOnly = true,
    ),
    HYPEROS_NOTIFICATION_DISPLAY(
        displayName = "Notification display",
        summary = "Floating notifications, lock screen, badges and permanent notifications, in all channels an app " +
            "has created so far",
        isHyperOsOnly = true,
    ),
    HYPEROS_NETWORK(
        displayName = "Network access",
        summary = "Wi-Fi, and mobile data on the inserted SIM cards, for apps that were cut off in the Security app",
        isHyperOsOnly = true,
    ),
    HYPEROS_BATTERY(
        displayName = "Battery saver: No restrictions",
        summary = "Keeps HyperOS from freezing third-party apps in the background and from dropping them from the " +
            "Doze allowlist",
        isHyperOsOnly = true,
    ),
    ;

    /** Says what the stage does on the kind of device it runs on. */
    fun summaryOn(isHyperOs: Boolean): String = if (isHyperOs) summaryOnHyperOs else summary

    companion object {
        /** Lists the stages a device can run. */
        fun availableOn(isHyperOs: Boolean): List<StageId> = entries.filter { isHyperOs || !it.isHyperOsOnly }
    }
}
