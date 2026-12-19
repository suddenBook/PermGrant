package io.github.suddenbook.permgrant.ui.preview

import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.ui.control.ControlScreen
import io.github.suddenbook.permgrant.ui.exclusions.ExclusionsScreen
import io.github.suddenbook.permgrant.ui.report.ReportScreen
import io.github.suddenbook.permgrant.ui.state.ExclusionAppItem
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme

/**
 * Renders a light-theme Compose preview of the Control screen with connected root status and audit badges.
 */
@Preview(name = "ControlLight", showBackground = true, widthDp = 412, heightDp = 915)
@Composable
fun ControlScreenLightPreview() {
    PermGrantTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ControlScreen(
                uiState = previewConnectedUiState(),
                runProgress = { null },
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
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
}

/**
 * Renders a dark-theme Compose preview of the Control screen.
 */
@Preview(
    name = "ControlDark",
    showBackground = true,
    widthDp = 412,
    heightDp = 915,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun ControlScreenDarkPreview() {
    PermGrantTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ControlScreen(
                uiState = previewConnectedUiState(),
                runProgress = { null },
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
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
}

/**
 * Renders a light-theme Compose preview of the Exclusions screen.
 */
@Preview(name = "ExclusionsLight", showBackground = true, widthDp = 412, heightDp = 915)
@Composable
fun ExclusionsScreenPreview() {
    PermGrantTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ExclusionsScreen(
                uiState = previewConnectedUiState(),
                queryState = rememberTextFieldState(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                onFilterChange = {},
                onToggleExclusion = {},
                onClearAllExclusions = {},
                onReloadApps = {},
            )
        }
    }
}

/**
 * Renders a light-theme Compose preview of the Report screen populated with sample audit data.
 */
@Preview(name = "ReportLight", showBackground = true, widthDp = 412, heightDp = 915)
@Composable
fun ReportScreenPreview() {
    PermGrantTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ReportScreen(
                report = previewReport(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                onRunAuditFromEmpty = {},
                onCopyReport = {},
                onShareReport = {},
            )
        }
    }
}

private fun previewConnectedUiState(): PermGrantUiState = PermGrantUiState(
    rootState = RootConnectionState.Connected(
        RootEnvironmentInfo(
            isRootAvailable = true,
            uid = 0,
            rootBackendName = "KernelSU 3.4.2",
            sdkInt = 37,
            androidRelease = "17",
            activeUserIds = listOf(0, 10),
            ecmSupported = true,
        ),
    ),
    settingsLoaded = true,
    pendingByStage = mapOf(
        StageId.RUNTIME_PERMISSIONS to 14,
        StageId.APP_OPS to 23,
        StageId.NOTIFICATIONS to 0,
        StageId.NOTIFICATION_ACCESS to 2,
        StageId.BACKGROUND_DATA to 9,
        StageId.AUTO_REVOKE_HIBERNATION to 18,
        StageId.RESTRICTED_SETTINGS to 3,
    ),
    totalInstalledAppsCount = 412,
    filteredExclusionApps = listOf(
        ExclusionAppItem("com.example.banking", "Banking App", false, listOf(0), true),
        ExclusionAppItem("com.example.chat", "Messenger", false, listOf(0, 10), false),
        ExclusionAppItem("com.android.systemui", "System UI", true, listOf(0), false),
    ),
)

private fun previewReport(): BatchRunReport = BatchRunReport(
    timestampEpochMs = 1_700_000_000_000L,
    dryRun = true,
    cancelled = false,
    totalElapsedMs = 3_420L,
    userIds = listOf(0, 10),
    stageResults = listOf(
        StageExecutionResult(
            stageId = StageId.RUNTIME_PERMISSIONS,
            dryRun = true,
            elapsedMs = 810L,
            perUserMetrics = listOf(
                StageUserMetrics(
                    userId = 0,
                    packagesEvaluated = 380,
                    actionableCount = 14,
                    alreadyCleanCount = 612,
                    flagsClearedCount = 5,
                ),
            ),
        ),
        StageExecutionResult(
            stageId = StageId.APP_OPS,
            dryRun = true,
            elapsedMs = 1_190L,
            perUserMetrics = listOf(
                StageUserMetrics(
                    userId = 0,
                    packagesEvaluated = 380,
                    actionableCount = 23,
                    alreadyCleanCount = 910,
                    breakdownByKey = mapOf(
                        "MANAGE_EXTERNAL_STORAGE" to 8,
                        "GET_USAGE_STATS" to 6,
                        "SYSTEM_ALERT_WINDOW" to 9,
                    ),
                ),
            ),
        ),
    ),
    appOpsFlushed = false,
)
