package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Represents an installed package snapshot for one Android user profile. */
@Serializable
data class InstalledAppDescriptor(
    val packageName: String,
    val userId: Int,
    val uid: Int,
    val isSystemApp: Boolean,
    val targetSdkVersion: Int,
    val requestedPermissions: List<String> = emptyList(),
    val isPersistent: Boolean = false,
    /** True when no other package runs under this uid, so a uid-level AppOps mode touches this package alone. */
    val hasDedicatedUid: Boolean = false,
    /** True when the user hides the app's notifications in HyperOS's Security app, so that they are to stay off. */
    val hasHiddenNotifications: Boolean = false,
)
