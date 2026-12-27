package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Summarizes the privileged root session and target device environment observed by RootService. */
@Serializable
data class RootEnvironmentInfo(
    val isRootAvailable: Boolean,
    val uid: Int,
    val rootBackendName: String,
    val sdkInt: Int,
    val androidRelease: String,
    val activeUserIds: List<Int>,
    val ecmSupported: Boolean,
    /** Present only on HyperOS and MIUI, whose own permission layer has stages of its own. */
    val hyperOs: HyperOsInfo? = null,
)
