package io.github.suddenbook.permgrant.ui

import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies when the UI state allows an audit or a grant to start. */
class PermGrantUiStateTest {
    private val ready = connectedUiState()

    @Test
    fun runMayStartWhenRootIsConnectedSettingsAreLoadedAndNothingRuns() {
        assertTrue(ready.canExecute)
    }

    @Test
    fun runMayNotStartWithoutRoot() {
        assertFalse(ready.copy(rootState = RootConnectionState.Checking).canExecute)
        assertFalse(ready.copy(rootState = RootConnectionState.Unavailable("denied")).canExecute)
    }

    @Test
    fun runMayNotStartBeforeSettingsHaveLoaded() {
        assertFalse(ready.copy(settingsLoaded = false).canExecute)
    }

    @Test
    fun runMayNotStartWhileAResetOfTheSettingsIsUnacknowledged() {
        assertFalse(ready.copy(settingsResetPending = true).canExecute)
    }

    @Test
    fun runMayNotStartWhileAnotherOneIsActive() {
        assertFalse(ready.copy(isRunning = true).canExecute)
    }

    @Test
    fun runMayNotStartWhenTheSettingsSelectNothing() {
        val nothingSelected = PersistedAppSettings(
            scope = GrantScopeConfig(includeThirdParty = false, includeSystem = false),
        )

        assertFalse(ready.copy(settings = nothingSelected).canExecute)
    }
}
