package io.github.suddenbook.permgrant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private val settingsFileWasReset = MutableStateFlow(false)

private val Context.settingsDataStore: DataStore<PersistedAppSettings> by dataStore(
    fileName = "permgrant_settings.json",
    serializer = PersistedAppSettingsSerializer,
    corruptionHandler = ReplaceFileCorruptionHandler {
        settingsFileWasReset.value = true
        PersistedAppSettingsSerializer.defaultValue
    },
)

/**
 * Keeps the settings in a typed DataStore file.
 *
 * DataStore reads, transforms and writes on its own IO scope and runs updates one after another, which is what
 * makes [update] atomic.
 */
class DataStoreSettingsRepository(
    private val dataStore: DataStore<PersistedAppSettings>,
    private val resetFlag: MutableStateFlow<Boolean>,
) : SettingsRepository {
    /** Opens the one settings file of this app. */
    constructor(context: Context) : this(context.applicationContext.settingsDataStore, settingsFileWasReset)

    /**
     * A file that cannot be read yields nothing and is tried again. Emitting defaults instead would present a
     * scope without the user's exclusions as if it were what they had saved.
     */
    override val settings: Flow<PersistedAppSettings> = dataStore.data.retryWhen { cause, _ ->
        if (cause is IOException) {
            delay(READ_RETRY_DELAY_MS)
            true
        } else {
            false
        }
    }

    override val wasReset: StateFlow<Boolean> = resetFlag.asStateFlow()

    override fun acknowledgeReset() {
        resetFlag.value = false
    }

    override suspend fun update(transform: (PersistedAppSettings) -> PersistedAppSettings): PersistedAppSettings =
        dataStore.updateData { current -> transform(current) }

    private companion object {
        const val READ_RETRY_DELAY_MS = 2_000L
    }
}
