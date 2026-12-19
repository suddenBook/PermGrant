package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Summarizes the privileged root session and target device environment observed by RootService.
 *
 * @property isRootAvailable True when the service is executing with uid 0 (shape: scalar Boolean, units: flag).
 * @property uid Effective Linux UID of the root process (shape: scalar Int, units: POSIX UID).
 * @property rootBackendName Detected root implementation string such as Magisk or KernelSU (shape: scalar String, units: label).
 * @property sdkInt Device Android API level (shape: scalar Int, units: Android SDK level).
 * @property androidRelease Human-readable Android version string (shape: scalar String, units: version string).
 * @property activeUserIds Currently running Android user IDs discovered on the device (shape: [N] Ints, units: Android user IDs).
 * @property ecmSupported True when Android 15+ Enhanced Confirmation Manager is available (shape: scalar Boolean, units: flag).
 */
@Serializable
data class RootEnvironmentInfo(
    val isRootAvailable: Boolean,
    val uid: Int,
    val rootBackendName: String,
    val sdkInt: Int,
    val androidRelease: String,
    val activeUserIds: List<Int>,
    val ecmSupported: Boolean,
)
