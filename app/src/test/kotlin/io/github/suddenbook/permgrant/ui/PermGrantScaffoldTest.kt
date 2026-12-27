package io.github.suddenbook.permgrant.ui

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.ui.navigation.PermGrantActions
import io.github.suddenbook.permgrant.ui.navigation.PermGrantScaffold
import io.github.suddenbook.permgrant.ui.state.ExclusionAppItem
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.state.UserMessage
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the navigation shell: what a tab keeps while another one is shown, where system back leads, how the
 * screens follow new state, and what happens to one-off messages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PermGrantScaffoldTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var uiState by mutableStateOf(connectedUiState())
    private val startedRuns = mutableListOf<Boolean>()
    private val shownMessages = mutableListOf<Long>()
    private var resetAcknowledgements = 0
    private val actions = PermGrantActions(
        onRetryRoot = {},
        onReloadApps = {},
        onStartRun = { dryRun -> startedRuns += dryRun },
        onCancelRun = {},
        onUpdateScope = {},
        onToggleStage = { _, _ -> },
        onToggleUndeclaredAppOps = {},
        onRequestHazardousAppOps = {},
        onConfirmHazardousOps = {},
        onDismissHazardousOps = {},
        onToggleSensitiveHyperOsSwitches = {},
        onToggleNotificationSounds = {},
        onFilterChange = {},
        onToggleExclusion = {},
        onClearAllExclusions = {},
        onMessageShown = { id -> shownMessages += id },
        onAcknowledgeSettingsReset = { resetAcknowledgements++ },
        onCopyReport = {},
        onShareReport = {},
    )

    @Test
    fun aSettingsResetIsShownUntilTheUserAcknowledgesIt() {
        uiState = connectedUiState().copy(settingsResetPending = true)
        composeRule.setContent { Shell() }

        composeRule.onNodeWithText("Settings were reset").assertIsDisplayed()
        composeRule.onNodeWithText("Grant all").assertIsNotEnabled()

        composeRule.onNodeWithText("I will check them").performClick()
        assertEquals(1, resetAcknowledgements)

        uiState = connectedUiState()
        composeRule.onNodeWithText("Settings were reset").assertDoesNotExist()
        composeRule.onNodeWithText("Grant all").assertIsEnabled()
    }

    @Test
    fun tabKeepsItsScrollPositionWhileAnotherTabIsShown() {
        composeRule.setContent { Shell() }
        scrollControlListToItsEnd()
        val scrolledTo = controlListOffset()

        selectTab("Exclusions")
        composeRule.onNodeWithText("Search app name or package").assertIsDisplayed()
        selectTab("Control")

        assertEquals(scrolledTo, controlListOffset())
        composeRule.onNodeWithText(LAST_STAGE).assertIsDisplayed()
        composeRule.onNodeWithText(ROOT_BANNER).assertDoesNotExist()
    }

    @Test
    fun selectedTabAndTheStateOfTheOtherTabsSurviveRecreation() {
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent { Shell() }
        scrollControlListToItsEnd()
        val scrolledTo = controlListOffset()
        selectTab("Report")

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNode(tab("Report")).assertIsSelected()
        composeRule.onNodeWithText("No report yet").assertIsDisplayed()
        selectTab("Control")
        assertEquals(scrolledTo, controlListOffset())

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.onNode(tab("Control")).assertIsSelected()
        assertEquals(scrolledTo, controlListOffset())
        composeRule.onNodeWithText(LAST_STAGE).assertIsDisplayed()
    }

    @Test
    fun runAuditOnTheReportTabIsEnabledOnceRootConnects() {
        uiState = PermGrantUiState(rootState = RootConnectionState.Checking, settingsLoaded = true)
        composeRule.setContent { Shell() }
        selectTab("Report")
        composeRule.onNodeWithText("Run audit").assertIsNotEnabled()

        composeRule.runOnIdle { uiState = connectedUiState() }

        composeRule.onNodeWithText("Run audit").assertIsEnabled()
    }

    @Test
    fun runAuditOnTheEmptyReportStartsADryRunAndReturnsToControl() {
        composeRule.setContent { Shell() }
        selectTab("Report")

        composeRule.onNodeWithText("Run audit").performClick()

        assertEquals(listOf(true), startedRuns)
        composeRule.onNode(tab("Control")).assertIsSelected()
    }

    @Test
    fun stageSectionStartsFromItsDefaultWhenANewReportArrives() {
        uiState = connectedUiState().copy(latestReport = auditReport(timestampEpochMs = 1L))
        composeRule.setContent { Shell() }
        selectTab("Report")
        stageSection().assert(hasStateDescription("Expanded"))
        stageSection().performClick()
        stageSection().assert(hasStateDescription("Collapsed"))

        composeRule.runOnIdle { uiState = uiState.copy(latestReport = auditReport(timestampEpochMs = 2L)) }

        stageSection().assert(hasStateDescription("Expanded"))
    }

    @Test
    fun stageSectionStartsFromItsDefaultWhenTheReportTabIsOpenedAgainAfterANewRun() {
        uiState = connectedUiState().copy(latestReport = auditReport(timestampEpochMs = 1L))
        composeRule.setContent { Shell() }
        selectTab("Report")
        stageSection().performClick()
        stageSection().assert(hasStateDescription("Collapsed"))
        selectTab("Control")

        composeRule.runOnIdle { uiState = uiState.copy(latestReport = auditReport(timestampEpochMs = 2L)) }
        selectTab("Report")

        stageSection().assert(hasStateDescription("Expanded"))
    }

    @Test
    fun stageSectionKeepsWhatTheUserChoseWhileTheSameReportIsShown() {
        uiState = connectedUiState().copy(latestReport = auditReport(timestampEpochMs = 1L))
        composeRule.setContent { Shell() }
        selectTab("Report")
        stageSection().performClick()
        selectTab("Control")

        selectTab("Report")

        stageSection().assert(hasStateDescription("Collapsed"))
    }

    @Test
    fun backOnAnotherTabReturnsToControl() {
        composeRule.setContent { Shell() }
        selectTab("Report")

        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }

        composeRule.onNode(tab("Control")).assertIsSelected()
        composeRule.onNodeWithText("Grant all").assertIsDisplayed()
    }

    @Test
    fun backIsInterceptedOnlyAwayFromControl() {
        composeRule.setContent { Shell() }
        composeRule.runOnIdle { assertFalse(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks()) }

        selectTab("Exclusions")

        composeRule.runOnIdle { assertTrue(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks()) }
    }

    @Test
    fun viewActionOfACompletionMessageOpensTheReportAndAcknowledgesTheMessage() {
        uiState = connectedUiState().copy(latestReport = auditReport(), userMessage = UserMessage(7L, COMPLETION))
        composeRule.setContent { Shell() }
        composeRule.onNodeWithText(COMPLETION).assertIsDisplayed()

        composeRule.onNodeWithText("View").performClick()

        composeRule.onNode(tab("Report")).assertIsSelected()
        assertEquals(listOf(7L), shownMessages)
    }

    @Test
    fun completionMessageWithTheViewActionGoesAwayByItself() {
        uiState = connectedUiState().copy(latestReport = auditReport(), userMessage = UserMessage(7L, COMPLETION))
        composeRule.setContent { Shell() }
        composeRule.onNodeWithText("View").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(LONG_SNACKBAR_MILLIS + 1_000L)

        composeRule.onNodeWithText("View").assertDoesNotExist()
        assertEquals(listOf(7L), shownMessages)
    }

    @Test
    fun contentKeepsClearOfABarAtTheSideOfTheWindow() {
        composeRule.setContent { Shell() }

        applyWindowInsets(navigationBars = Insets.of(40, 0, 0, 0))

        composeRule.onNodeWithText(ROOT_BANNER).assertLeftPositionInRootIsEqualTo(40.dp + SCREEN_PADDING)
    }

    @Test
    fun exclusionsListStaysAboveTheKeyboardNextToANavigationBar() {
        uiState = connectedUiState().withApps(APP_COUNT)
        composeRule.setContent { Shell() }
        selectTab("Exclusions")

        applyWindowInsets(navigationBars = Insets.of(0, 0, 0, NAVIGATION_BAR), ime = Insets.of(0, 0, 0, KEYBOARD))

        val list = composeRule.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        assertTrue("the list ends at ${list.bottom}, under the keyboard", list.bottom <= keyboardTop())
        assertTrue("the list has no height left", list.bottom > list.top)
    }

    @Test
    fun exclusionsListEndsAtTheKeyboardNextToANavigationRail() {
        uiState = connectedUiState().withApps(APP_COUNT)
        composeRule.setContent { Shell(NavigationSuiteType.WideNavigationRailCollapsed) }
        selectTab("Exclusions")

        applyWindowInsets(navigationBars = Insets.of(0, 0, 0, NAVIGATION_BAR), ime = Insets.of(0, 0, 0, KEYBOARD))

        // The list pads its content by the navigation bar inset, so its own edge lies that far below the
        // keyboard's and the content ends where the keyboard begins.
        val list = composeRule.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        assertEquals(keyboardTop() + NAVIGATION_BAR.dp, list.bottom)
    }

    @Test
    fun compactWindowListsTheTabsInABarBelowTheContent() {
        composeRule.setContent { Shell() }

        val control = composeRule.onNode(tab("Control")).getUnclippedBoundsInRoot()
        val report = composeRule.onNode(tab("Report")).getUnclippedBoundsInRoot()
        assertEquals(control.top, report.top)
        assertTrue(control.left < report.left)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun wideWindowListsTheTabsInARailBesideTheContent() {
        composeRule.setContent { Shell() }

        val control = composeRule.onNode(tab("Control")).getUnclippedBoundsInRoot()
        val report = composeRule.onNode(tab("Report")).getUnclippedBoundsInRoot()
        assertEquals(control.left, report.left)
        assertTrue(control.top < report.top)
    }

    @Test
    fun navigationTypeCanBePinnedRegardlessOfTheWindow() {
        composeRule.setContent { Shell(NavigationSuiteType.WideNavigationRailCollapsed) }

        val control = composeRule.onNode(tab("Control")).getUnclippedBoundsInRoot()
        val report = composeRule.onNode(tab("Report")).getUnclippedBoundsInRoot()
        assertEquals(control.left, report.left)
        assertTrue(control.top < report.top)
    }

    /** The shell under test; without a pinned type it picks its navigation from the window, as the app does. */
    @Composable
    private fun Shell(pinnedNavigation: NavigationSuiteType? = null) {
        val exclusionQuery = remember { TextFieldState() }
        PermGrantTheme(dynamicColor = false) {
            if (pinnedNavigation == null) {
                PermGrantScaffold(
                    uiState = uiState,
                    runProgress = { null },
                    exclusionQuery = exclusionQuery,
                    actions = actions,
                )
            } else {
                PermGrantScaffold(
                    uiState = uiState,
                    runProgress = { null },
                    exclusionQuery = exclusionQuery,
                    actions = actions,
                    navigationSuiteType = pinnedNavigation,
                )
            }
        }
    }

    /** Hands the composition the insets a window would report, which the bare test window never has. */
    private fun applyWindowInsets(navigationBars: Insets, ime: Insets = Insets.NONE) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), navigationBars)
            .setInsets(WindowInsetsCompat.Type.ime(), ime)
            .setVisible(WindowInsetsCompat.Type.ime(), ime != Insets.NONE)
            .build()
        composeRule.runOnUiThread {
            val content = composeRule.activity.findViewById<ViewGroup>(android.R.id.content)
            ViewCompat.dispatchApplyWindowInsets(content.getChildAt(0), insets)
        }
    }

    private fun keyboardTop(): Dp = composeRule.onRoot().getUnclippedBoundsInRoot().bottom - KEYBOARD.dp

    private fun PermGrantUiState.withApps(count: Int) = copy(
        totalInstalledAppsCount = count,
        filteredExclusionApps = List(count) { index ->
            ExclusionAppItem(
                packageName = "com.example.app$index",
                displayLabel = "App $index",
                isSystemApp = false,
                userIds = listOf(0),
                isExcluded = false,
            )
        },
    )

    private fun tab(label: String): SemanticsMatcher =
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun selectTab(label: String) {
        composeRule.onNode(tab(label)).performClick()
    }

    private fun stageSection(): SemanticsNodeInteraction = composeRule.onNodeWithText(STAGE)

    private fun scrollControlListToItsEnd() {
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(CONTROL_ITEM_COUNT - 1)
        composeRule.onNodeWithText(LAST_STAGE).assertIsDisplayed()
        composeRule.onNodeWithText(ROOT_BANNER).assertDoesNotExist()
    }

    private fun controlListOffset(): Float = composeRule.onNode(hasScrollToIndexAction())
        .fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange]
        .value()

    private companion object {
        const val ROOT_BANNER = "KernelSU 3.4.2 · uid 0"
        const val STAGE = "Runtime permissions"
        const val COMPLETION = "Audit complete: 12 pending items across 1 user(s)."
        const val LONG_SNACKBAR_MILLIS = 10_000L
        const val APP_COUNT = 30
        const val NAVIGATION_BAR = 48
        const val KEYBOARD = 250

        /** The padding the Control list adds at its sides. */
        val SCREEN_PADDING = 16.dp

        /** Banner, actions, scope and the stages heading come before one row per stage. */
        val CONTROL_ITEM_COUNT = 4 + StageId.availableOn(isHyperOs = false).size
        val LAST_STAGE = StageId.availableOn(isHyperOs = false).last().displayName
    }
}
