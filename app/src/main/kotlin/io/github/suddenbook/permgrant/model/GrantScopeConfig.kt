package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Defines which installed apps and Android user profiles are targeted by an audit or grant run. */
@Serializable
data class GrantScopeConfig(
    val includeThirdParty: Boolean = true,
    val includeSystem: Boolean = true,
    val allRunningUsers: Boolean = true,
    val excludedPackages: Set<String> = emptySet(),
) {
    /** True when at least one app category is selected, so the scope can match a package at all. */
    val includesAnyCategory: Boolean
        get() = includeThirdParty || includeSystem

    /** Returns a copy in which the exclusion of the package is flipped. */
    fun withExclusionToggled(packageName: String): GrantScopeConfig = copy(
        excludedPackages = if (packageName in excludedPackages) {
            excludedPackages - packageName
        } else {
            excludedPackages + packageName
        },
    )
}
