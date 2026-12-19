package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Defines which installed apps and Android user profiles are targeted by an audit or grant run.
 *
 * @property includeThirdParty Whether non-system packages are included (shape: scalar Boolean, units: flag).
 * @property includeSystem Whether system packages are included (shape: scalar Boolean, units: flag).
 * @property allRunningUsers Whether every active Android user profile is scanned instead of user 0 only (shape: scalar Boolean, units: flag).
 * @property excludedPackages Package names skipped across all users (shape: set of [N] Strings, units: Android package names).
 */
@Serializable
data class GrantScopeConfig(
    val includeThirdParty: Boolean = true,
    val includeSystem: Boolean = true,
    val allRunningUsers: Boolean = true,
    val excludedPackages: Set<String> = emptySet(),
)
