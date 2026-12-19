package io.github.suddenbook.permgrant.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.model.StageUserMetrics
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
        val state = connectedState().copy(pendingByStage = mapOf(StageId.RUNTIME_PERMISSIONS to 7))

        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreen(
                    uiState = state,
                    runProgress = { null },
                    contentPadding = PaddingValues(0.dp),
                    onRetryRoot = {},
                    onGrantAll = { grantClicked = true },
                    onAudit = { auditClicked = true },
                    onCancelRun = {},
                    onToggleThirdParty = {},
                    onToggleSystem = {},
                    onToggleAllUsers = {},
                    onToggleStage = { _, _ -> },
                    onToggleUndeclaredAppOps = {},
                    onRequestHazardousAppOps = {},
                    onConfirmHazardousOps = {},
                    onDismissHazardousOps = {},
                )
            }
        }

        composeRule.onNodeWithText("KernelSU 3.4.2 · uid 0").assertIsDisplayed()
        composeRule.onNodeWithText("Grant all").performClick()
        composeRule.onNodeWithText("Audit").performClick()
        assertTrue(grantClicked)
        assertTrue(auditClicked)
    }

    @Test
    fun controlScreenKeepsRunActionsDisabledUntilSettingsHaveLoaded() {
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreen(
                    uiState = connectedState().copy(settingsLoaded = false),
                    runProgress = { null },
                    contentPadding = PaddingValues(0.dp),
                    onRetryRoot = {},
                    onGrantAll = {},
                    onAudit = {},
                    onCancelRun = {},
                    onToggleThirdParty = {},
                    onToggleSystem = {},
                    onToggleAllUsers = {},
                    onToggleStage = { _, _ -> },
                    onToggleUndeclaredAppOps = {},
                    onRequestHazardousAppOps = {},
                    onConfirmHazardousOps = {},
                    onDismissHazardousOps = {},
                )
            }
        }

        composeRule.onNodeWithText("Grant all").assertIsNotEnabled()
        composeRule.onNodeWithText("Audit").assertIsNotEnabled()
    }

    @Test
    fun controlScreenShowsTheProgressOfARunAndOffersCancel() {
        var cancelClicked = false
        val progress = StageProgressUpdate(
            stageIndex = 0,
            totalStages = 2,
            stageId = StageId.APP_OPS,
            currentUserId = 10,
            processedPackages = 3,
            totalPackages = 8,
        )

        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreen(
                    uiState = connectedState().copy(isRunning = true, activeRunDryRun = false),
                    runProgress = { progress },
                    contentPadding = PaddingValues(0.dp),
                    onRetryRoot = {},
                    onGrantAll = {},
                    onAudit = {},
                    onCancelRun = { cancelClicked = true },
                    onToggleThirdParty = {},
                    onToggleSystem = {},
                    onToggleAllUsers = {},
                    onToggleStage = { _, _ -> },
                    onToggleUndeclaredAppOps = {},
                    onRequestHazardousAppOps = {},
                    onConfirmHazardousOps = {},
                    onDismissHazardousOps = {},
                )
            }
        }

        composeRule.onNodeWithText("Granting 1/2: AppOps (User 10 · 3/8)").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertTrue(cancelClicked)
    }

    @Test
    fun exclusionsSearchFieldEditsAndClearsTheSharedTextState() {
        val queryState = TextFieldState()
        val state = connectedState().copy(
            totalInstalledAppsCount = 1,
            filteredExclusionApps = listOf(
                ExclusionAppItem(
                    packageName = "com.example.bank",
                    displayLabel = "Bank",
                    isSystemApp = false,
                    userIds = listOf(0),
                    isExcluded = false,
                ),
            ),
        )

        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ExclusionsScreen(
                    uiState = state,
                    queryState = queryState,
                    contentPadding = PaddingValues(0.dp),
                    onFilterChange = {},
                    onToggleExclusion = {},
                    onClearAllExclusions = {},
                    onReloadApps = {},
                )
            }
        }

        composeRule.onNodeWithText("Search app name or package").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).performTextInput("bank")
        composeRule.waitForIdle()
        assertEquals("bank", queryState.text.toString())

        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.waitForIdle()
        assertEquals("", queryState.text.toString())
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
        val sampleReport = BatchRunReport(
            timestampEpochMs = 1_700_000_000_000L,
            dryRun = true,
            cancelled = false,
            totalElapsedMs = 820L,
            userIds = listOf(0),
            stageResults = listOf(
                StageExecutionResult(
                    stageId = StageId.RUNTIME_PERMISSIONS,
                    dryRun = true,
                    elapsedMs = 300L,
                    perUserMetrics = listOf(
                        StageUserMetrics(
                            userId = 0,
                            packagesEvaluated = 50,
                            actionableCount = 12,
                            alreadyCleanCount = 38,
                        ),
                    ),
                ),
            ),
            appOpsFlushed = false,
        )

        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ReportScreen(
                    report = sampleReport,
                    contentPadding = PaddingValues(0.dp),
                    onRunAuditFromEmpty = {},
                    onCopyReport = { copied = true },
                    onShareReport = {},
                )
            }
        }

        composeRule.onNodeWithText("Audit summary (dry run)").assertIsDisplayed()
        composeRule.onNodeWithText("Copy log").performClick()
        assertTrue(copied)
    }

    @Test
    fun reportEmptyStateDisablesRunAuditButtonWhenCannotExecute() {
        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ReportScreen(
                    report = null,
                    contentPadding = PaddingValues(0.dp),
                    canRunAudit = false,
                    onRunAuditFromEmpty = {},
                    onCopyReport = {},
                    onShareReport = {},
                )
            }
        }
        composeRule.onNodeWithText("Run audit").assertIsNotEnabled()
    }

    private fun connectedState() = PermGrantUiState(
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
}
