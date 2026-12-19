package io.github.suddenbook.permgrant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private val Context.settingsDataStore: DataStore<PersistedAppSettings> by dataStore(
    fileName = "permgrant_settings.json",
    serializer = PersistedAppSettingsSerializer,
    corruptionHandler = ReplaceFileCorruptionHandler { PersistedAppSettingsSerializer.defaultValue },
)

/**
 * Keeps the settings in a typed DataStore file.
 *
 * DataStore reads, transforms and writes on its own IO scope and runs updates one after another, which is what
 * makes [update] atomic.
 */
class DataStoreSettingsRepository(
    private val dataStore: DataStore<PersistedAppSettings>,
) : SettingsRepository {
    /** Opens the one settings file of this app. */
    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    /**
     * A file that cannot be read shows up as default settings. The read is then tried again, so the stream does
     * not end on the defaults while the store itself has recovered.
     */
    override val settings: Flow<PersistedAppSettings> = dataStore.data.retryWhen { cause, _ ->
        if (cause is IOException) {
            emit(PersistedAppSettingsSerializer.defaultValue)
            delay(READ_RETRY_DELAY_MS)
            true
        } else {
            false
        }
    }

    override suspend fun update(transform: (PersistedAppSettings) -> PersistedAppSettings): PersistedAppSettings =
        dataStore.updateData { current -> transform(current) }

    private companion object {
        const val READ_RETRY_DELAY_MS = 2_000L
    }
}
