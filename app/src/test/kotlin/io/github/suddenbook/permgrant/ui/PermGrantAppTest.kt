package io.github.suddenbook.permgrant.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.fakes.FakeRootSession
import io.github.suddenbook.permgrant.fakes.FakeSettingsRepository
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.ui.navigation.PermGrantApp
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModel
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs the screens on top of the real ViewModel, from the tap on a switch to the setting it leaves in the store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h3000dp")
class PermGrantAppTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val session = FakeRootSession()
    private val settings = FakeSettingsRepository()

    @Test
    fun everySwitchOfAHyperOsDeviceChangesItsOwnStoredSetting() {
        session.connectOutcome = RootConnectionState.Connected(
            FakeRootSession.sampleEnvironment().copy(hyperOs = HyperOsInfo("HyperOS 3.0", isInternational = false)),
        )
        val viewModel = PermGrantViewModel(session, settings, { emptyMap() }, Dispatchers.Main)
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) { PermGrantApp(viewModel) }
        }
        val defaults = StageToggleConfig()
        val flippedByTitle = mapOf(
            "Include safe permission-less AppOps" to defaults.copy(includeUndeclaredAppOps = false),
            "Include sensitive switches" to defaults.copy(includeSensitiveHyperOsSwitches = false),
            "Include sound and vibration" to defaults.copy(includeNotificationSounds = false),
        ) + StageId.entries.associate { it.displayName to defaults.withStage(it, !defaults.isStageEnabled(it)) }

        for ((title, flipped) in flippedByTitle) {
            val switch = composeRule.onNodeWithText(title)

            switch.performClick()
            composeRule.waitForIdle()
            assertEquals(title, flipped, settings.storedSettings.stages)

            switch.performClick()
            composeRule.waitForIdle()
            assertEquals(title, defaults, settings.storedSettings.stages)
        }
    }
}
