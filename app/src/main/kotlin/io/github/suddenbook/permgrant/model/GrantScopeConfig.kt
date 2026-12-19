package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Defines which installed apps and Android user profiles are targeted by an audit or grant run. */
@Serializable
data class GrantScopeConfig(
    val includeThirdParty: Boolean = true,
    val includeSystem: Boolean = true,
    val allRunningUsers: Boolean = true,
    val excludedPackages: Set<String> = emptySet(),
)
