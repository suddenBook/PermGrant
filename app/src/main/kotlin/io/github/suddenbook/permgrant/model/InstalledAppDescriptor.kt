package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Represents an installed package snapshot for one Android user profile.
 *
 * @property packageName Unique Android package identifier (shape: scalar String, units: package name).
 * @property userId Android user profile ID owning this package instance (shape: scalar Int, units: Android user ID).
 * @property uid Effective multi-user Linux UID for the package instance (shape: scalar Int, units: Android UID).
 * @property isSystemApp True when ApplicationInfo.FLAG_SYSTEM is set (shape: scalar Boolean, units: flag).
 * @property targetSdkVersion Manifest targetSdkVersion of the package (shape: scalar Int, units: Android SDK level).
 * @property requestedPermissions Manifest-declared uses-permission strings (shape: [N] Strings, units: Android permission names).
 * @property isPersistent True when ApplicationInfo.FLAG_PERSISTENT is set (shape: scalar Boolean, units: flag).
 */
@Serializable
data class InstalledAppDescriptor(
    val packageName: String,
    val userId: Int,
    val uid: Int,
    val isSystemApp: Boolean,
    val targetSdkVersion: Int,
    val requestedPermissions: List<String> = emptyList(),
    val isPersistent: Boolean = false,
)
