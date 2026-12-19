package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Persisted user preferences stored locally in Jetpack DataStore.
 *
 * @property scope Saved package and user scope configuration (shape: scalar GrantScopeConfig, units: configuration record).
 * @property stages Saved enablement switches for all 8 stages and AppOps tiers (shape: scalar StageToggleConfig, units: configuration record).
 * @property useDynamicColor Whether Material You dynamic color is enabled on Android 13+ (shape: scalar Boolean, units: flag).
 */
@Serializable
data class PersistedAppSettings(
    val scope: GrantScopeConfig = GrantScopeConfig(),
    val stages: StageToggleConfig = StageToggleConfig(),
    val useDynamicColor: Boolean = true,
)
