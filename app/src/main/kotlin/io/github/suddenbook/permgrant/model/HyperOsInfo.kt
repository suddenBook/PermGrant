package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** What the root service found on a device that runs Xiaomi's HyperOS, or MIUI before it. */
@Serializable
data class HyperOsInfo(
    /** Product name and version as people know it, such as "HyperOS 3.0" or "MIUI 14". */
    val versionName: String,
    /** International builds leave runtime permissions to Android; builds for China manage those themselves too. */
    val isInternational: Boolean,
) {
    /** Version and kind of build in one line. Builds for China restrict more than international ones. */
    val description: String
        get() = "$versionName (${if (isInternational) "international build" else "China build"})"
}
