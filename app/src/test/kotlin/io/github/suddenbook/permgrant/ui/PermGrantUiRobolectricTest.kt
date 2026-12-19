package io.github.suddenbook.permgrant.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.ui.control.ControlScreen
import io.github.suddenbook.permgrant.ui.control.HazardousOpsDialog
import io.github.suddenbook.permgrant.ui.report.ReportScreen
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.state.RootConnectionState
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme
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
        val state = PermGrantUiState(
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
            pendingByStage = mapOf(StageId.RUNTIME_PERMISSIONS to 7),
        )

        composeRule.setContent {
            PermGrantTheme(dynamicColor = false) {
                ControlScreen(
                    uiState = state,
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
}
