package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Compact per-package record transferred over AIDL to populate the Exclusions screen safely
 * well under Android's 1 MB Binder transaction buffer limit.
 *
 * @property packageName Unique Android package identifier (shape: scalar String, units: package name).
 * @property isSystemApp True when the package carries ApplicationInfo.FLAG_SYSTEM (shape: scalar Boolean, units: flag).
 * @property userIds Active user profile IDs where this package is installed (shape: [U] Ints, units: Android user IDs).
 */
@Serializable
data class ExclusionAppCandidate(
    val packageName: String,
    val isSystemApp: Boolean,
    val userIds: List<Int>,
)
