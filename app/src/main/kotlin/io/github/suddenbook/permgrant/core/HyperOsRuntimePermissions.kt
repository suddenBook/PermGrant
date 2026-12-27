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
}
