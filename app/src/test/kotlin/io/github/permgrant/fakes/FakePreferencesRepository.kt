package io.github.permgrant.fakes

import io.github.permgrant.data.PreferencesRepository
import io.github.permgrant.model.GrantScopeConfig
import io.github.permgrant.model.PersistedAppSettings
import io.github.permgrant.model.StageToggleConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory fake PreferencesRepository for fast, deterministic ViewModel and UI tests.
 */
class FakePreferencesRepository(
    initial: PersistedAppSettings = PersistedAppSettings(),
) : PreferencesRepository {
    private val state = MutableStateFlow(initial)

    override val settingsFlow: Flow<PersistedAppSettings> = state

    override suspend fun updateScope(scope: GrantScopeConfig) {
        state.update { it.copy(scope = scope) }
    }

    override suspend fun updateStages(stages: StageToggleConfig) {
        state.update { it.copy(stages = stages) }
    }

    override suspend fun togglePackageExclusion(packageName: String) {
        state.update { current ->
            val next = if (packageName in current.scope.excludedPackages) {
                current.scope.excludedPackages - packageName
            } else {
                current.scope.excludedPackages + packageName
            }
            current.copy(scope = current.scope.copy(excludedPackages = next))
        }
    }

    override suspend fun clearExclusions() {
        state.update { it.copy(scope = it.scope.copy(excludedPackages = emptySet())) }
    }

    override suspend fun setDynamicColorEnabled(enabled: Boolean) {
        state.update { it.copy(useDynamicColor = enabled) }
    }
}
