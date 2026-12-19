package io.github.suddenbook.permgrant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageToggleConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString

private val Context.permGrantDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "permgrant_preferences",
)

/**
 * Jetpack DataStore Preferences implementation storing PermGrant settings safely off the main thread.
 */
class DataStorePreferencesRepository(
    context: Context,
) : PreferencesRepository {
    private val dataStore: DataStore<Preferences> = context.applicationContext.permGrantDataStore

    /**
     * Emits decoded PersistedAppSettings whenever preferences change, falling back to defaults on corruption.
     */
    override val settingsFlow: Flow<PersistedAppSettings> = dataStore.data.map { prefs ->
        val raw = prefs[KEY_SETTINGS_JSON]
        if (raw.isNullOrBlank()) {
            PersistedAppSettings()
        } else {
            runCatching { PermGrantJson.codec.decodeFromString<PersistedAppSettings>(raw) }
                .getOrDefault(PersistedAppSettings())
        }
    }

    /**
     * Persists an updated scope configuration atomically.
     *
     * @param scope Updated scope toggles and exclusions (shape: scalar GrantScopeConfig, units: configuration record).
     */
    override suspend fun updateScope(scope: GrantScopeConfig) {
        editSettings { current -> current.copy(scope = scope) }
    }

    /**
     * Persists an updated stage toggle configuration atomically.
     *
     * @param stages Updated stage toggle values (shape: scalar StageToggleConfig, units: configuration record).
     */
    override suspend fun updateStages(stages: StageToggleConfig) {
        editSettings { current -> current.copy(stages = stages) }
    }

    /**
     * Adds or removes a package from the persisted exclusion set atomically.
     *
     * @param packageName Android package name to toggle (shape: scalar String, units: package name).
     */
    override suspend fun togglePackageExclusion(packageName: String) {
        editSettings { current ->
            val updated = if (packageName in current.scope.excludedPackages) {
                current.scope.excludedPackages - packageName
            } else {
                current.scope.excludedPackages + packageName
            }
            current.copy(scope = current.scope.copy(excludedPackages = updated))
        }
    }

    /**
     * Empties the persisted package exclusion set atomically.
     */
    override suspend fun clearExclusions() {
        editSettings { current ->
            current.copy(scope = current.scope.copy(excludedPackages = emptySet()))
        }
    }

    /**
     * Persists whether Material You dynamic colors should be active.
     *
     * @param enabled Desired dynamic color flag (shape: scalar Boolean, units: flag).
     */
    override suspend fun setDynamicColorEnabled(enabled: Boolean) {
        editSettings { current -> current.copy(useDynamicColor = enabled) }
    }

    private suspend fun editSettings(transform: (PersistedAppSettings) -> PersistedAppSettings) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_SETTINGS_JSON]?.let { raw ->
                runCatching { PermGrantJson.codec.decodeFromString<PersistedAppSettings>(raw) }.getOrNull()
            } ?: PersistedAppSettings()
            prefs[KEY_SETTINGS_JSON] = PermGrantJson.codec.encodeToString(transform(current))
        }
    }

    companion object {
        private val KEY_SETTINGS_JSON = stringPreferencesKey("settings_json")
    }
}
