package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * One per-app switch of HyperOS's own permission layer, kept in an AppOps op that Android does not know.
 *
 * Only the framework of HyperOS lists these ops, and it lists them by number, so their names and meanings are set
 * down here. For every one of them MODE_ALLOWED is the open side.
 */
data class HyperOsSwitch(
    /** What the switch is reported under. */
    val name: String,
    val opCode: Int,
    /** Number of the record that keeps the switch as it is; null where HyperOS keeps no record that would last. */
    val recordNumber: Int? = null,
    /** Permissions of which a package has to request one for the switch to concern it; empty for every package. */
    val requestedWith: Set<String> = emptySet(),
    /** Manifest flag by which an app declines the switch. HyperOS then keeps it off for good. */
    val declinedBy: String? = null,
    val minTargetSdk: Int = 0,
    val maxTargetSdk: Int = Int.MAX_VALUE,
    /** True when the switch gives access to one-time codes, to something that costs money or to an identifier. */
    val isSensitive: Boolean = false,
    /** True when the switch hides folders, which apps notice only after the media storage has been told. */
    val hidesFolders: Boolean = false,
) {
    /** Tells whether the switch means anything for a package. */
    fun concerns(app: InstalledAppDescriptor): Boolean {
        if (app.targetSdkVersion !in minTargetSdk..maxTargetSdk) return false
        return requestedWith.isEmpty() || app.requestedPermissions.any { permission -> permission in requestedWith }
    }
}

/** An op of Android that HyperOS cuts down for every new app, to the time the app is open. It applies to a whole uid. */
data class HyperOsNarrowedOp(
    val opName: String,
    val recordNumber: Int,
    /** True when HyperOS offers no app more than the time it is open. An op that reaches this far counts as open. */
    val staysLimitedToOpenApps: Boolean = false,
)

/**
 * The switches of HyperOS that stand between an app and what it may do.
 *
 * Left out on purpose are ops that give the app itself nothing: hiding its screen from screen sharing, the reach of AI
 * agents, and ops that no version enforces. So is the op for isolated storage, because an app that leaves its isolated
 * area loses sight of the files it saved there.
 */
object HyperOsSwitches {
    /** Older apps are asked again and again, whatever is set, so a change would not last. */
    private const val FIRST_SDK_WITH_RUNTIME_PERMISSIONS: Int = 23

    /** Last target SDKs for which Android itself still lets an app switch Wi-Fi and Bluetooth. */
    private const val LAST_SDK_SWITCHING_WIFI: Int = 28
    private const val LAST_SDK_SWITCHING_BLUETOOTH: Int = 32

    /** Lets an app start on its own: at boot, for a broadcast, a job or a sync, or when another app calls it. */
    val AUTO_START = HyperOsSwitch(name = "AUTO_START", opCode = 10008, recordNumber = 14)

    /** What the autostart switch on screen shows in newer versions. It blocks nothing. */
    val AUTO_START_DISPLAY = HyperOsSwitch(name = "AUTO_START_SWITCH", opCode = 10053)

    /** Lets the boot broadcast through even while autostart is off. Only international builds ask for it. */
    val BOOT_COMPLETED = HyperOsSwitch(name = "BOOT_COMPLETED", opCode = 10007)

    /** Gives an app the list of installed apps instead of a list with nothing but itself. */
    val GET_INSTALLED_APPS = HyperOsSwitch(
        name = "GET_INSTALLED_APPS",
        opCode = 10022,
        recordNumber = 57,
        declinedBy = "do_not_need_get_installed_apps",
    )

    /** Gives an app the readings of the motion sensors. */
    val SHAKE = HyperOsSwitch(name = "SHAKE", opCode = 10044, recordNumber = 59, declinedBy = "do_not_need_shake")

    /** Every switch besides autostart, the sensitive ones last. */
    val PERMISSIONS: List<HyperOsSwitch> = listOf(
        HyperOsSwitch(name = "BACKGROUND_START_ACTIVITY", opCode = 10021, recordNumber = 56),
        HyperOsSwitch(name = "SHOW_WHEN_LOCKED", opCode = 10020, recordNumber = 55),
        HyperOsSwitch(name = "INSTALL_SHORTCUT", opCode = 10017, recordNumber = 52),
        GET_INSTALLED_APPS,
        SHAKE,
        HyperOsSwitch(
            name = "LIVE_WALL_PAPER",
            opCode = 10045,
            recordNumber = 26,
            declinedBy = "do_not_need_wall_paper",
        ),
        // Closed by the user, by the installer or by a rule from Xiaomi. Its record has a number beyond those that
        // can be written, and is dropped at the next update of the app anyway.
        HyperOsSwitch(name = "START_OTHER_APPS", opCode = 10049),
        // Drops notifications an app posts from the background. HyperOS applies its list again now and then.
        HyperOsSwitch(name = "POST_LOCAL_NOTIFICATION", opCode = 10033),
        HyperOsSwitch(
            name = "WIFI_CHANGE",
            opCode = 10001,
            recordNumber = 21,
            requestedWith = setOf("android.permission.CHANGE_WIFI_STATE"),
            minTargetSdk = FIRST_SDK_WITH_RUNTIME_PERMISSIONS,
            maxTargetSdk = LAST_SDK_SWITCHING_WIFI,
        ),
        // For newer apps HyperOS asks the user, which works. Without the question Android refuses them silently.
        HyperOsSwitch(
            name = "BLUETOOTH_CHANGE",
            opCode = 10002,
            recordNumber = 22,
            requestedWith = setOf("android.permission.BLUETOOTH_ADMIN", "android.permission.BLUETOOTH_CONNECT"),
            minTargetSdk = FIRST_SDK_WITH_RUNTIME_PERMISSIONS,
            maxTargetSdk = LAST_SDK_SWITCHING_BLUETOOTH,
        ),
        // The camera folder and the folders of WeChat and QQ. No permission of Android opens them once they are hidden.
        HyperOsSwitch(name = "ACCESS_GALLERY", opCode = 10034, recordNumber = 36, hidesFolders = true),
        HyperOsSwitch(name = "ACCESS_SOCIALITY", opCode = 10035, recordNumber = 35, hidesFolders = true),
        // The next group decides whether a granted permission yields the real data or an empty or blurred stand-in.
        HyperOsSwitch(
            name = "READ_SMS_REAL",
            opCode = 10028,
            recordNumber = 40,
            requestedWith = setOf("android.permission.READ_SMS"),
        ),
        HyperOsSwitch(
            name = "READ_CONTACTS_REAL",
            opCode = 10029,
            recordNumber = 41,
            requestedWith = setOf("android.permission.READ_CONTACTS"),
        ),
        HyperOsSwitch(
            name = "READ_CALENDAR_REAL",
            opCode = 10030,
            recordNumber = 42,
            requestedWith = setOf("android.permission.READ_CALENDAR"),
        ),
        HyperOsSwitch(
            name = "READ_CALL_LOG_REAL",
            opCode = 10031,
            recordNumber = 43,
            requestedWith = setOf("android.permission.READ_CALL_LOG"),
        ),
        HyperOsSwitch(
            name = "READ_PHONE_STATE_REAL",
            opCode = 10032,
            recordNumber = 44,
            requestedWith = setOf("android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS"),
        ),
        HyperOsSwitch(
            name = "ACCESS_LOCATION_REAL",
            opCode = 10036,
            recordNumber = 33,
            requestedWith = setOf(
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_FINE_LOCATION",
            ),
        ),
        // While it is off, HyperOS also takes the permission for the precise location away again.
        HyperOsSwitch(
            name = "ANDROID_LOCATION_REAL",
            opCode = 10043,
            requestedWith = setOf("android.permission.ACCESS_FINE_LOCATION"),
        ),
        // Messages from service numbers, which is where verification codes come from in China.
        HyperOsSwitch(
            name = "READ_NOTIFICATION_SMS",
            opCode = 10018,
            recordNumber = 53,
            requestedWith = setOf(
                "android.permission.READ_SMS",
                "android.permission.RECEIVE_SMS",
                "android.permission.RECEIVE_MMS",
            ),
            isSensitive = true,
        ),
        HyperOsSwitch(
            name = "SEND_MMS",
            opCode = 10004,
            recordNumber = 19,
            requestedWith = setOf("android.permission.INTERNET"),
            isSensitive = true,
        ),
        // While it is off, the app also sees zeros in place of its ANDROID_ID.
        HyperOsSwitch(name = "GET_OAID", opCode = 10037, isSensitive = true),
    )

    /**
     * Android's own special access that HyperOS takes back like one of its own switches, by the name its op and its
     * permission share, with the number of its record.
     */
    val SPECIAL_ACCESS_RECORDS: Map<String, Int> = mapOf("WRITE_SETTINGS" to 13, "SYSTEM_ALERT_WINDOW" to 25)

    /** Ops of Android that HyperOS narrows for every new app. */
    val NARROWED_OPS: List<HyperOsNarrowedOp> = listOf(
        HyperOsNarrowedOp(opName = "READ_CLIPBOARD", recordNumber = 38, staysLimitedToOpenApps = true),
        HyperOsNarrowedOp(opName = "WRITE_CLIPBOARD", recordNumber = 62),
        HyperOsNarrowedOp(opName = "AUDIO_MEDIA_VOLUME", recordNumber = 39),
    )

    /**
     * Runtime permissions whose op can stay limited, to the time an app is open or altogether, although the permission
     * is granted. Elsewhere Android derives the op from the permission; HyperOS keeps a mode of its own for these.
     */
    val SEPARATELY_LIMITED_PERMISSIONS: Set<String> = setOf(
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.GET_ACCOUNTS",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.READ_CALENDAR",
        "android.permission.WRITE_CALENDAR",
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.READ_SMS",
        "android.permission.RECEIVE_MMS",
        "android.permission.RECEIVE_WAP_PUSH",
        "android.permission.READ_CELL_BROADCASTS",
    )

    /** The records above that an international build keeps too. */
    val INTERNATIONAL_RECORDS: Set<Int> = setOf(13, 14, 21, 22, 25, 52, 53, 55, 56, 62)
}
