package io.github.suddenbook.permgrant.core

/**
 * Computes the deterministic grant priority rank for a dangerous runtime permission.
 *
 * Lower ranks are granted first so full media permissions supersede partial photo-picker
 * access and foreground location/sensor/health permissions precede background companions.
 *
 * @param permissionName Fully qualified Android permission identifier (shape: scalar String, units: permission name).
 * @return Ordinal priority rank where lower values execute first (shape: scalar Int, units: ordinal rank).
 */
fun computePermissionGrantOrder(permissionName: String): Int = when (permissionName) {
    "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" -> 0
    "android.permission.ACCESS_COARSE_LOCATION" -> 1
    "android.permission.ACCESS_FINE_LOCATION" -> 2
    "android.permission.BODY_SENSORS" -> 3
    "android.permission.ACCESS_MEDIA_LOCATION" -> 60
    "android.permission.ACCESS_BACKGROUND_LOCATION" -> 100
    "android.permission.BODY_SENSORS_BACKGROUND" -> 101
    "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" -> 102
    else -> 50
}
