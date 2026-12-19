package io.github.suddenbook.permgrant.fakes

import io.github.suddenbook.permgrant.data.SettingsRepository
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combineTransform
import kotlinx.coroutines.flow.updateAndGet
import java.io.IOException

/**
 * In-memory settings store that behaves like DataStore where callers can tell the difference: transforms run one
 * at a time against the latest stored value, while a test decides when observers get to see the result.
 */
class FakeSettingsRepository(
    initial: PersistedAppSettings = PersistedAppSettings(),
) : SettingsRepository {
    private val stored = MutableStateFlow(initial)
    private val emissionsHeld = MutableStateFlow(false)

    /** What a fresh read of the store would return, whether or not observers have seen it yet. */
    val storedSettings: PersistedAppSettings
        get() = stored.value

    /** When set, every update fails the way a broken disk would. */
    var updateFailure: IOException? = null

    override val wasReset = MutableStateFlow(false)

    override fun acknowledgeReset() {
        wasReset.value = false
    }

    override val settings: Flow<PersistedAppSettings> =
        combineTransform(stored, emissionsHeld) { value, held -> if (!held) emit(value) }

    override suspend fun update(transform: (PersistedAppSettings) -> PersistedAppSettings): PersistedAppSettings {
        updateFailure?.let { throw it }
        return stored.updateAndGet(transform)
    }

    /** Keeps observers on the value they last saw, as if the store had not reported back yet. */
    fun holdEmissions() {
        emissionsHeld.value = true
    }

    /** Lets observers catch up with the stored value. */
    fun releaseEmissions() {
        emissionsHeld.value = false
    }
}
