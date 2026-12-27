package io.github.suddenbook.permgrant.core

/**
 * What HyperOS builds for China do with Android's runtime permissions. International builds leave them to Android.
 */
object HyperOsRuntimePermissions {
    /**
     * Permissions of HyperOS's own that are enforced by the op of a switch alone. An app that holds the permission
     * without the op stops asking and still gets nothing.
     */
    val ENFORCING_OPS: Map<String, HyperOsSwitch> = mapOf(
        "com.android.permission.GET_INSTALLED_APPS" to HyperOsSwitches.GET_INSTALLED_APPS,
        "com.android.permission.SHAKE" to HyperOsSwitches.SHAKE,
    )

    /**
     * Numbers of the records that keep a permission granted. A permission that is missing here is never taken back, or
     * only together with one that is listed, as background location is.
     */
    val RECORD_NUMBERS: Map<String, Int> = mapOf(
        "android.permission.SEND_SMS" to 0,
        "android.permission.CALL_PHONE" to 1,
        "android.permission.ACCEPT_HANDOVER" to 1,
        "android.permission.WRITE_CONTACTS" to 3,
        "android.permission.WRITE_CALL_LOG" to 4,
        "android.permission.ACCESS_COARSE_LOCATION" to 5,
        "android.permission.ACCESS_FINE_LOCATION" to 5,
        "android.permission.READ_PHONE_STATE" to 6,
        "android.permission.READ_PHONE_NUMBERS" to 6,
        "android.permission.RECEIVE_SMS" to 7,
        "android.permission.RECEIVE_MMS" to 7,
        "android.permission.CAMERA" to 12,
        "android.permission.POST_NOTIFICATIONS" to 15,
        "android.permission.RECORD_AUDIO" to 17,
        "android.permission.WRITE_CALENDAR" to 23,
        "android.permission.READ_CALENDAR" to 24,
        "android.permission.READ_SMS" to 28,
        "android.permission.READ_CALL_LOG" to 30,
        "android.permission.READ_CONTACTS" to 31,
        "android.permission.BLUETOOTH_ADVERTISE" to 32,
        "android.permission.BLUETOOTH_CONNECT" to 32,
        "android.permission.BLUETOOTH_SCAN" to 32,
        "android.permission.UWB_RANGING" to 32,
        "android.permission.NEARBY_WIFI_DEVICES" to 32,
        "android.permission.ACTIVITY_RECOGNITION" to 37,
        "android.permission.READ_EXTERNAL_STORAGE" to 45,
        "android.permission.WRITE_EXTERNAL_STORAGE" to 45,
        "android.permission.BODY_SENSORS" to 46,
        "android.permission.GET_ACCOUNTS" to 47,
        "com.android.voicemail.permission.ADD_VOICEMAIL" to 48,
        "android.permission.USE_SIP" to 49,
        "android.permission.ANSWER_PHONE_CALLS" to 50,
        "android.permission.PROCESS_OUTGOING_CALLS" to 50,
        "com.android.permission.GET_INSTALLED_APPS" to 57,
        "com.android.permission.SHAKE" to 59,
        "com.hyperos.permission.READ_NOTE" to 10,
        "com.hyperos.permission.READ_RECORD" to 11,
    )
}
