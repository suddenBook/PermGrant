package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Persisted user preferences stored locally in Jetpack DataStore. */
@Serializable
data class PersistedAppSettings(
    val scope: GrantScopeConfig = GrantScopeConfig(),
    val stages: StageToggleConfig = StageToggleConfig(),
    val useDynamicColor: Boolean = true,
)
