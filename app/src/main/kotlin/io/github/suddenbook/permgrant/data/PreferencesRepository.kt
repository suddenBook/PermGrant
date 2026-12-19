package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageToggleConfig
import kotlinx.coroutines.flow.Flow

/**
 * Persistence contract for saving scope filters, stage switches, theme settings, and exclusions.
 */
interface PreferencesRepository {
    /** Stream of persisted application settings. */
    val settingsFlow: Flow<PersistedAppSettings>

    /** Replaces the saved scope configuration. */
    suspend fun updateScope(scope: GrantScopeConfig)

    /** Replaces the saved stage enablement configuration. */
    suspend fun updateStages(stages: StageToggleConfig)

    /** Toggles whether a specific package is excluded from batch operations. */
    suspend fun togglePackageExclusion(packageName: String)

    /**
     * Clears every package from the saved exclusion set.
     */
    suspend fun clearExclusions()

    /** Saves the Material You dynamic color preference. */
    suspend fun setDynamicColorEnabled(enabled: Boolean)
}
