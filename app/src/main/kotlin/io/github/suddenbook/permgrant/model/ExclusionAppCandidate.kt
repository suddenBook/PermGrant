package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Compact per-package record transferred over AIDL to populate the Exclusions screen safely
 * well under Android's 1 MB Binder transaction buffer limit.
 */
@Serializable
data class ExclusionAppCandidate(
    val packageName: String,
    val isSystemApp: Boolean,
    val userIds: List<Int>,
)
