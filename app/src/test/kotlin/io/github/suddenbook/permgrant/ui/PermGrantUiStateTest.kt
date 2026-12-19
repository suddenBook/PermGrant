package io.github.suddenbook.permgrant.ui

import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.state.RootConnectionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies when the UI state allows an audit or a grant to start. */
class PermGrantUiStateTest {
    private val ready = PermGrantUiState(
        rootState = RootConnectionState.Connected(
            RootEnvironmentInfo(
                isRootAvailable = true,
                uid = 0,
                rootBackendName = "KernelSU 3.4.2",
                sdkInt = 37,
                androidRelease = "17",
                activeUserIds = listOf(0),
                ecmSupported = true,
            ),
        ),
        settingsLoaded = true,
    )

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
