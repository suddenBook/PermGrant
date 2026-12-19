package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageToggleConfig
import kotlinx.coroutines.flow.Flow

/**
 * Persistence contract for saving scope filters, stage switches, theme settings, and exclusions.
 */
interface PreferencesRepository {
    /** Stream of persisted application settings (shape: Flow<PersistedAppSettings>, units: settings snapshots). */
    val settingsFlow: Flow<PersistedAppSettings>

    /**
     * Replaces the saved scope configuration.
     *
     * @param scope Updated scope toggles and exclusions (shape: scalar GrantScopeConfig, units: configuration record).
     */
    suspend fun updateScope(scope: GrantScopeConfig)

    /**
     * Replaces the saved stage enablement configuration.
     *
     * @param stages Updated stage toggle values (shape: scalar StageToggleConfig, units: configuration record).
     */
    suspend fun updateStages(stages: StageToggleConfig)

    /**
     * Toggles whether a specific package is excluded from batch operations.
     *
     * @param packageName Package identifier to add or remove from exclusions (shape: scalar String, units: package name).
     */
    suspend fun togglePackageExclusion(packageName: String)

    /**
     * Clears every package from the saved exclusion set.
     */
    suspend fun clearExclusions()

    /**
     * Saves the Material You dynamic color preference.
     *
     * @param enabled True to enable Android 13+ dynamic wallpaper colors (shape: scalar Boolean, units: flag).
     */
    suspend fun setDynamicColorEnabled(enabled: Boolean)
}
