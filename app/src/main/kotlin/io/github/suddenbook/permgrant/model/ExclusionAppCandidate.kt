package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** One installed package as the root service lists it for the Exclusions screen, with the users that have it. */
@Serializable
data class ExclusionAppCandidate(
    val packageName: String,
    val isSystemApp: Boolean,
    val userIds: List<Int>,
)
