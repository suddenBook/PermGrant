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
)
