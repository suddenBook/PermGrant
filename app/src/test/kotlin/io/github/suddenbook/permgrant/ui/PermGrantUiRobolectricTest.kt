package io.github.suddenbook.permgrant.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.ui.control.ControlScreen
import io.github.suddenbook.permgrant.ui.control.HazardousOpsDialog
import io.github.suddenbook.permgrant.ui.exclusions.ExclusionsScreen
import io.github.suddenbook.permgrant.ui.report.ReportScreen
import io.github.suddenbook.permgrant.ui.state.ExclusionAppItem
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Local Robolectric Compose UI behavior tests executed with main-thread enforcement enabled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PermGrantUiRobolectricTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun controlScreenShowsRootStatusPrimaryCtasAndInvokesCallbacks() {
        var grantClicked = false
        var auditClicked = false
        val state = connectedUiState().copy(pendingByStage = mapOf(StageId.RUNTIME_PERMISSIONS to 7))

        setControlScreen(state, onGrantAll = { grantClicked = true }, onAudit = { auditClicked = true })

        composeRule.onNodeWithText(ROOT_BANNER).assertIsDisplayed()
        composeRule.onNodeWithText("Grant all").performClick()
        composeRule.onNodeWithText("Audit").performClick()
        assertTrue(grantClicked)
        assertTrue(auditClicked)
    }

    @Test
    fun controlScreenKeepsRunActionsDisabledUntilSettingsHaveLoaded() {
        setControlScreen(connectedUiState().copy(settingsLoaded = false))

        composeRule.onNodeWithText("Grant all").assertIsNotEnabled()
        composeRule.onNodeWithText("Audit").assertIsNotEnabled()
    }

    @Test
    fun controlScreenShowsTheProgressOfARunAndOffersCancel() {
        var cancelClicked = false

        setControlScreen(
            state = connectedUiState().copy(isRunning = true, activeRunDryRun = false),
            runProgress = { RUN_PROGRESS },
            onCancelRun = { cancelClicked = true },
        )

        composeRule.onNodeWithText(RUN_PROGRESS_LINE).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(cancelClicked)
    }

    @Test
    fun controlScreenAnnouncesRootStatusPolitelyButNotTheRunProgress() {
        setControlScreen(
            state = connectedUiState().copy(isRunning = true, activeRunDryRun = false),
            runProgress = { RUN_PROGRESS },
        )

        composeRule.onNodeWithText(ROOT_BANNER)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        composeRule.onNodeWithText(RUN_PROGRESS_LINE)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun controlScreenDisablesTheStageRowsWhileARunIsActive() {
        setControlScreen(connectedUiState().copy(isRunning = true))

        composeRule.onNodeWithText(StageId.RUNTIME_PERMISSIONS.displayName).assertIsNotEnabled()
    }

    @Test
    fun controlScreenMarksItsSectionTitlesAsHeadings() {
        setControlScreen(connectedUiState())

        composeRule.onNodeWithText("Scope").assert(isHeading())
        composeRule.onNodeWithText("Stages").assert(isHeading())
    }

    @Test
    fun controlScreenCountsExcludedPackagesInTheSingularAndThePlural() {
        var state by mutableStateOf(connectedUiState().withExcluded("com.example.bank"))
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreenUnderTest(state)
            }
        }
        composeRule.onNodeWithText("1 package excluded in Exclusions tab").assertIsDisplayed()

        composeRule.runOnIdle { state = connectedUiState().withExcluded("com.example.bank", "com.example.chat") }

        composeRule.onNodeWithText("2 packages excluded in Exclusions tab").assertIsDisplayed()
    }

    @Test
    fun controlScreenKeepsTheSidePaddingItIsGivenAndAddsItsOwn() {
        setControlScreen(connectedUiState(), contentPadding = SIDE_INSETS)

        composeRule.onNodeWithText(ROOT_BANNER)
            .assertLeftPositionInRootIsEqualTo(START_INSET + 16.dp)
            .assertWidthIsEqualTo(windowWidth() - START_INSET - END_INSET - 32.dp)
    }

    @Test
    @Config(qualifiers = WIDE_WINDOW)
    fun controlScreenCapsItsContentColumnOnAWideWindowAndCentresIt() {
        setControlScreen(connectedUiState())

        composeRule.onNodeWithText(ROOT_BANNER)
            .assertWidthIsEqualTo(840.dp)
            .assertLeftPositionInRootIsEqualTo((windowWidth() - 840.dp) / 2)
    }

    @Test
    fun exclusionsSearchFieldEditsAndClearsTheSharedTextState() {
        val queryState = TextFieldState()

        setExclusionsScreen(connectedUiState().withApps(app("com.example.bank", "Bank")), queryState = queryState)

        composeRule.onNodeWithText("Search app name or package").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).performTextInput("bank")
        composeRule.waitForIdle()
        assertEquals("bank", queryState.text.toString())

        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.waitForIdle()
        assertEquals("", queryState.text.toString())
    }

    @Test
    fun exclusionRowIsACheckboxThatShowsAndTogglesTheExclusion() {
        val toggled = mutableListOf<String>()
        val state = connectedUiState().withApps(
            app("com.example.bank", "Bank", isExcluded = true),
            app("com.example.chat", "Chat"),
        )

        setExclusionsScreen(state, onToggleExclusion = { toggled += it })

        composeRule.onNodeWithText("Bank").assert(isCheckbox()).assertIsOn()
        composeRule.onNodeWithText("Chat").assert(isCheckbox()).assertIsOff().performClick()
        assertEquals(listOf("com.example.chat"), toggled)
    }

    @Test
    fun exclusionsFiltersAndCountScrollAwayWhileTheSearchFieldStays() {
        val apps = List(40) { index -> app("com.example.app$index", "App $index") }
        setExclusionsScreen(connectedUiState().withApps(*apps.toTypedArray()))
        composeRule.onNodeWithText("System").assertIsDisplayed()
        composeRule.onNodeWithText("Showing 40 of 40 packages · PermGrant auto-protected").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(apps.size)

        composeRule.onNodeWithText("System").assertDoesNotExist()
        composeRule.onNodeWithText("Showing 40 of 40 packages · PermGrant auto-protected").assertDoesNotExist()
        composeRule.onNodeWithText("Search app name or package").assertIsDisplayed()
    }

    @Test
    fun exclusionsKeepFiltersAndReloadReachableWhileNoPackagesAreLoaded() {
        var reloaded = false

        setExclusionsScreen(connectedUiState(), onReloadApps = { reloaded = true })

        composeRule.onNodeWithText("No packages loaded yet").assertIsDisplayed()
        composeRule.onNodeWithText("System").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Reload installed packages").performClick()
        assertTrue(reloaded)
    }

    @Test
    fun exclusionsScreenKeepsTheSidePaddingItIsGiven() {
        setExclusionsScreen(
            state = connectedUiState().withApps(app("com.example.bank", "Bank")),
            contentPadding = SIDE_INSETS,
        )

        composeRule.onNodeWithText("Bank")
            .assertLeftPositionInRootIsEqualTo(START_INSET)
            .assertWidthIsEqualTo(windowWidth() - START_INSET - END_INSET)
        composeRule.onNodeWithText("Showing 1 of 1 packages · PermGrant auto-protected")
            .assertLeftPositionInRootIsEqualTo(START_INSET + 16.dp)
    }

    @Test
    @Config(qualifiers = WIDE_WINDOW)
    fun exclusionsScreenCapsItsContentColumnOnAWideWindowAndCentresIt() {
        setExclusionsScreen(connectedUiState().withApps(app("com.example.bank", "Bank")))

        composeRule.onNodeWithText("Bank")
            .assertWidthIsEqualTo(840.dp)
            .assertLeftPositionInRootIsEqualTo((windowWidth() - 840.dp) / 2)
    }

    @Test
    @Config(qualifiers = TALL_WINDOW)
    fun controlScreenHasTheHyperOsSectionOnlyOnHyperOs() {
        var state by mutableStateOf(connectedUiState())
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreenUnderTest(state)
            }
        }
        composeRule.onNodeWithText("Stages").assertIsDisplayed()
        composeRule.onNodeWithText("HyperOS", substring = true).assertDoesNotExist()
        for (stageId in StageId.entries) {
            val row = composeRule.onNodeWithText(stageId.displayName)
            if (stageId.isHyperOsOnly) row.assertDoesNotExist() else row.assertIsDisplayed()
        }

        composeRule.runOnIdle { state = connectedUiState(hyperOs = HYPEROS) }

        composeRule.onNodeWithText("HyperOS and MIUI (experimental)").assert(isHeading()).assertIsDisplayed()
        composeRule.onNodeWithText("not yet tried on a device", substring = true).assertIsDisplayed()
        for (stageId in StageId.entries) composeRule.onNodeWithText(stageId.displayName).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = TALL_WINDOW)
    fun hyperOsStagesShowTheirSwitchesOnlyWhileTheyAreOn() {
        var stages by mutableStateOf(StageToggleConfig())
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreenUnderTest(
                    connectedUiState(hyperOs = HYPEROS).copy(settings = PersistedAppSettings(stages = stages)),
                )
            }
        }
        composeRule.onNodeWithText(SENSITIVE_SWITCHES).assertIsOn()
        composeRule.onNodeWithText(NOTIFICATION_SOUNDS).assertIsOn()

        composeRule.runOnIdle { stages = StageToggleConfig(hyperOsPermissions = false) }
        composeRule.onNodeWithText(SENSITIVE_SWITCHES).assertDoesNotExist()
        composeRule.onNodeWithText(NOTIFICATION_SOUNDS).assertIsDisplayed()

        composeRule.runOnIdle { stages = StageToggleConfig(hyperOsNotificationDisplay = false) }
        composeRule.onNodeWithText(SENSITIVE_SWITCHES).assertIsDisplayed()
        composeRule.onNodeWithText(NOTIFICATION_SOUNDS).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = TALL_WINDOW)
    fun theStagesThatCostBatteryAndNoOthersSaySo() {
        setControlScreen(connectedUiState(hyperOs = HYPEROS))

        val rowsWithBadge = StageId.entries.filter { stageId ->
            val row = composeRule.onNodeWithText(stageId.displayName).fetchSemanticsNode()
            hasText("Battery impact").matches(row)
        }

        assertEquals(listOf(StageId.BATTERY_WHITELIST, StageId.HYPEROS_BATTERY), rowsWithBadge)
    }

    @Test
    @Config(qualifiers = TALL_WINDOW)
    fun batteryAllowlistPromisesToBePermanentOnlyWhereItIs() {
        var state by mutableStateOf(connectedUiState())
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreenUnderTest(state)
            }
        }
        val permanent = composeRule.onNodeWithText("Permanent DeviceIdle", substring = true)
        permanent.assertIsDisplayed()

        composeRule.runOnIdle { state = connectedUiState(hyperOs = HYPEROS) }

        permanent.assertDoesNotExist()
    }

    @Test
    fun rootBannerNamesTheHyperOsVersionAndTheKindOfBuild() {
        var hyperOs by mutableStateOf(HYPEROS)
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreenUnderTest(connectedUiState(hyperOs = hyperOs))
            }
        }
        composeRule.onNodeWithText("Android 17 (API 37) · Users 0 · ECM active · HyperOS 3.0 (China build)")
            .assertIsDisplayed()

        composeRule.runOnIdle { hyperOs = HYPEROS.copy(isInternational = true) }

        composeRule.onNodeWithText("HyperOS 3.0 (international build)", substring = true).assertIsDisplayed()
    }

    @Test
    fun hazardousOpsDialogConfirmsAndDismissesCleanly() {
        var confirmed = false
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                HazardousOpsDialog(
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText("Enable hazardous AppOps?").assertIsDisplayed()
        composeRule.onNodeWithText("Enable override").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun reportScreenDisplaysSummaryMetricsAndCopyAction() {
        var copied = false

        setReportScreen(auditReport(), onCopyReport = { copied = true })

        composeRule.onNodeWithText("Audit summary (dry run)").assertIsDisplayed()
        composeRule.onNodeWithText("Copy log").performClick()
        assertTrue(copied)
    }

    @Test
    fun reportScreenKeepsTheSidePaddingItIsGivenAndAddsItsOwn() {
        setReportScreen(auditReport(), contentPadding = SIDE_INSETS)

        composeRule.onNodeWithText(StageId.RUNTIME_PERMISSIONS.displayName)
            .assertLeftPositionInRootIsEqualTo(START_INSET + 16.dp)
            .assertWidthIsEqualTo(windowWidth() - START_INSET - END_INSET - 32.dp)
    }

    @Test
    @Config(qualifiers = WIDE_WINDOW)
    fun reportScreenCapsItsContentColumnOnAWideWindowAndCentresIt() {
        setReportScreen(auditReport())

        composeRule.onNodeWithText(StageId.RUNTIME_PERMISSIONS.displayName)
            .assertWidthIsEqualTo(840.dp)
            .assertLeftPositionInRootIsEqualTo((windowWidth() - 840.dp) / 2)
    }

    @Test
    fun reportScreenMarksItsSectionTitlesAsHeadings() {
        setReportScreen(auditReport().copy(warnings = listOf("User 10 is locked.")))

        composeRule.onNodeWithText("Audit summary (dry run)").assert(isHeading())
        composeRule.onNodeWithText("Warnings").assert(isHeading())
        composeRule.onNodeWithText("User 0 (50 packages)").assert(isHeading())
    }

    @Test
    fun reportStageHeaderIsAButtonThatSaysWhetherItsDetailsAreOpen() {
        setReportScreen(auditReport())
        val header = composeRule.onNodeWithText(StageId.RUNTIME_PERMISSIONS.displayName)

        header.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .assert(hasStateDescription("Expanded"))
            .assert(hasClickLabel("collapse details"))
        header.performClick()

        header.assert(hasStateDescription("Collapsed")).assert(hasClickLabel("expand details"))
        composeRule.onNodeWithText("User 0 (50 packages)").assertDoesNotExist()
    }

    @Test
    fun reportStageSectionStartsFromItsDefaultWhenANewReportArrives() {
        var report by mutableStateOf(auditReport(timestampEpochMs = 1L, pending = 0))
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ReportScreen(
                    report = report,
                    contentPadding = PaddingValues(),
                    onRunAuditFromEmpty = {},
                    onCopyReport = {},
                    onShareReport = {},
                )
            }
        }
        val header = composeRule.onNodeWithText(StageId.RUNTIME_PERMISSIONS.displayName)
        header.assert(hasStateDescription("Collapsed")).performClick()
        header.assert(hasStateDescription("Expanded"))

        composeRule.runOnIdle { report = auditReport(timestampEpochMs = 2L, pending = 0) }

        header.assert(hasStateDescription("Collapsed"))
    }

    @Test
    fun reportEmptyStateDisablesRunAuditButtonWhenCannotExecute() {
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ReportScreen(
                    report = null,
                    contentPadding = PaddingValues(),
                    canRunAudit = false,
                    onRunAuditFromEmpty = {},
                    onCopyReport = {},
                    onShareReport = {},
                )
            }
        }
        composeRule.onNodeWithText("Run audit").assertIsNotEnabled()
    }

    private fun setControlScreen(
        state: PermGrantUiState,
        contentPadding: PaddingValues = PaddingValues(),
        runProgress: () -> StageProgressUpdate? = { null },
        onGrantAll: () -> Unit = {},
        onAudit: () -> Unit = {},
        onCancelRun: () -> Unit = {},
    ) {
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreenUnderTest(state, contentPadding, runProgress, onGrantAll, onAudit, onCancelRun)
            }
        }
    }

    @Composable
    private fun ControlScreenUnderTest(
        state: PermGrantUiState,
        contentPadding: PaddingValues = PaddingValues(),
        runProgress: () -> StageProgressUpdate? = { null },
        onGrantAll: () -> Unit = {},
        onAudit: () -> Unit = {},
        onCancelRun: () -> Unit = {},
    ) {
        ControlScreen(
            uiState = state,
            runProgress = runProgress,
            contentPadding = contentPadding,
            onRetryRoot = {},
            onGrantAll = onGrantAll,
            onAudit = onAudit,
            onCancelRun = onCancelRun,
            onToggleThirdParty = {},
            onToggleSystem = {},
            onToggleAllUsers = {},
            onToggleStage = { _, _ -> },
            onToggleUndeclaredAppOps = {},
            onRequestHazardousAppOps = {},
            onConfirmHazardousOps = {},
            onDismissHazardousOps = {},
            onToggleSensitiveHyperOsSwitches = {},
            onToggleNotificationSounds = {},
        )
    }

    private fun setExclusionsScreen(
        state: PermGrantUiState,
        contentPadding: PaddingValues = PaddingValues(),
        queryState: TextFieldState = TextFieldState(),
        onToggleExclusion: (String) -> Unit = {},
        onReloadApps: () -> Unit = {},
    ) {
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ExclusionsScreen(
                    uiState = state,
                    queryState = queryState,
                    contentPadding = contentPadding,
                    onFilterChange = {},
                    onToggleExclusion = onToggleExclusion,
                    onClearAllExclusions = {},
                    onReloadApps = onReloadApps,
                )
            }
        }
    }

    private fun setReportScreen(
        report: BatchRunReport,
        contentPadding: PaddingValues = PaddingValues(),
        onCopyReport: () -> Unit = {},
    ) {
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ReportScreen(
                    report = report,
                    contentPadding = contentPadding,
                    onRunAuditFromEmpty = {},
                    onCopyReport = { onCopyReport() },
                    onShareReport = {},
                )
            }
        }
    }

    private fun PermGrantUiState.withExcluded(vararg packages: String) =
        copy(settings = PersistedAppSettings(scope = GrantScopeConfig(excludedPackages = packages.toSet())))

    private fun PermGrantUiState.withApps(vararg apps: ExclusionAppItem) =
        copy(totalInstalledAppsCount = apps.size, filteredExclusionApps = apps.toList())

    private fun app(packageName: String, label: String, isExcluded: Boolean = false) = ExclusionAppItem(
        packageName = packageName,
        displayLabel = label,
        isSystemApp = false,
        userIds = listOf(0),
        isExcluded = isExcluded,
    )

    private fun windowWidth(): Dp = composeRule.onRoot().getUnclippedBoundsInRoot().right

    private fun isCheckbox(): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)

    private fun hasClickLabel(label: String): SemanticsMatcher =
        SemanticsMatcher("click label is '$label'") { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }

    private companion object {
        val RUN_PROGRESS = StageProgressUpdate(
            stageIndex = 0,
            totalStages = 2,
            stageId = StageId.APP_OPS,
            currentUserId = 10,
            processedPackages = 3,
            totalPackages = 8,
        )
        const val RUN_PROGRESS_LINE = "Granting 1/2: AppOps (User 10 · 3/8)"
        const val ROOT_BANNER = "KernelSU 3.4.2 · uid 0"
        const val WIDE_WINDOW = "w1280dp-h800dp"

        /** Shows the whole Control list at once, which would otherwise leave out the rows that are scrolled away. */
        const val TALL_WINDOW = "w411dp-h3000dp"
        const val SENSITIVE_SWITCHES = "Include sensitive switches"
        const val NOTIFICATION_SOUNDS = "Include sound and vibration"
        val HYPEROS = HyperOsInfo(versionName = "HyperOS 3.0", isInternational = false)

        /** Insets at the sides of the window, as a cutout or a side navigation bar gives in landscape. */
        val START_INSET = 40.dp
        val END_INSET = 24.dp
        val SIDE_INSETS = PaddingValues(start = START_INSET, end = END_INSET)
    }
}
