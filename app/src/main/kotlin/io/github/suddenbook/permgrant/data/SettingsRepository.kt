package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.model.PersistedAppSettings
import kotlinx.coroutines.flow.Flow

/** Access to the persisted settings: a stream to read them and one atomic way to change them. */
interface SettingsRepository {
    /** Emits the stored settings, then every later change. */
    val settings: Flow<PersistedAppSettings>

    /**
     * Applies the transform to the value in the store as one atomic step and returns what is stored afterwards.
     *
     * Updates take effect in the order they are issued, each seeing the result of the one before, so a change
     * built from an outdated copy can never overwrite a newer one.
     */
    suspend fun update(transform: (PersistedAppSettings) -> PersistedAppSettings): PersistedAppSettings
}
