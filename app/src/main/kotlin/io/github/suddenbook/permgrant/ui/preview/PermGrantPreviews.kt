package io.github.suddenbook.permgrant.ui.preview

import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.HyperOsInfo
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.RootEnvironmentInfo
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.ui.control.ControlScreen
import io.github.suddenbook.permgrant.ui.exclusions.ExclusionsScreen
import io.github.suddenbook.permgrant.ui.navigation.PermGrantActions
import io.github.suddenbook.permgrant.ui.navigation.PermGrantScaffold
import io.github.suddenbook.permgrant.ui.report.ReportScreen
import io.github.suddenbook.permgrant.ui.state.ExclusionAppItem
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme

/**
 * The windows every screen is previewed in: a phone in light and dark and on its side, an unfolded foldable and a
 * tablet.
 */
@Preview(name = "Phone", device = Devices.PHONE, showBackground = true)
@Preview(
    name = "PhoneDark",
    device = Devices.PHONE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL,
)
@Preview(
    name = "PhoneLandscape",
    device = "spec:width=411dp,height=891dp,orientation=landscape",
    showBackground = true,
)
@Preview(name = "Foldable", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Tablet", device = Devices.TABLET, showBackground = true)
private annotation class WindowPreviews

/** A phone and a tablet in light and dark, tall enough to show the Control tab of a HyperOS device from end to end. */
@Preview(name = "Phone", device = "spec:width=411dp,height=2700dp", showBackground = true)
@Preview(
    name = "PhoneDark",
    device = "spec:width=411dp,height=2700dp",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL,
)
@Preview(name = "Tablet", device = "spec:width=1280dp,height=2000dp,dpi=240", showBackground = true)
@Preview(
    name = "TabletDark",
    device = "spec:width=1280dp,height=2000dp,dpi=240",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL,
)
private annotation class HyperOsPreviews

/** The whole app frame around the Control tab; shows the navigation bar turn into a rail on wider windows. */
@WindowPreviews
@Composable
private fun PermGrantScaffoldPreview() {
    PermGrantTheme(dynamicColor = false) {
        PermGrantScaffold(
            uiState = previewUiState(),
            runProgress = { null },
            exclusionQuery = rememberTextFieldState(),
            actions = previewActions(),
        )
    }
}

/** The app frame around the Control tab of a HyperOS device, with the stages only such a device has. */
@HyperOsPreviews
@Composable
private fun HyperOsScaffoldPreview() {
    PermGrantTheme(dynamicColor = false) {
        PermGrantScaffold(
            uiState = previewHyperOsUiState(),
            runProgress = { null },
            exclusionQuery = rememberTextFieldState(),
            actions = previewActions(),
        )
    }
}

@WindowPreviews
@Composable
private fun ControlScreenPreview() {
    PreviewSurface {
        ControlScreen(
            uiState = previewUiState(),
            runProgress = { null },
            contentPadding = PaddingValues(),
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
            onToggleSensitiveHyperOsSwitches = {},
            onToggleNotificationSounds = {},
        )
    }
}

@WindowPreviews
@Composable
private fun ExclusionsScreenPreview() {
    PreviewSurface {
        ExclusionsScreen(
            uiState = previewUiState(),
            queryState = rememberTextFieldState(),
            contentPadding = PaddingValues(),
            onFilterChange = {},
            onToggleExclusion = {},
            onClearAllExclusions = {},
            onReloadApps = {},
        )
    }
}

@WindowPreviews
@Composable
private fun ReportScreenPreview() {
    PreviewSurface {
        ReportScreen(
            report = previewReport(),
            contentPadding = PaddingValues(),
            onRunAuditFromEmpty = {},
            onCopyReport = {},
            onShareReport = {},
        )
    }
}

@Composable
private fun PreviewSurface(content: @Composable () -> Unit) {
    PermGrantTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.background, content = content)
    }
}

private fun previewActions() = PermGrantActions(
    onRetryRoot = {},
    onReloadApps = {},
    onStartRun = {},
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
    onMessageShown = {},
    onAcknowledgeSettingsReset = {},
    onCopyReport = {},
    onShareReport = {},
)

private fun previewUiState(): PermGrantUiState = PermGrantUiState(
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
    settings = PersistedAppSettings(
        scope = GrantScopeConfig(excludedPackages = setOf("com.example.banking")),
    ),
    settingsLoaded = true,
    latestReport = previewReport(),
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
        ExclusionAppItem("com.example.maps", "Maps", false, listOf(0), false),
        ExclusionAppItem("com.example.notes", "Notes", false, listOf(0, 10), false),
        ExclusionAppItem("com.android.settings", "Settings", true, listOf(0, 10), false),
        ExclusionAppItem("com.android.systemui", "System UI", true, listOf(0), false),
    ),
)

private fun previewHyperOsUiState(): PermGrantUiState = previewUiState().let { state ->
    state.copy(
        rootState = RootConnectionState.Connected(
            RootEnvironmentInfo(
                isRootAvailable = true,
                uid = 0,
                rootBackendName = "KernelSU 3.4.2",
                sdkInt = 36,
                androidRelease = "16",
                activeUserIds = listOf(0, 999),
                ecmSupported = true,
                hyperOs = HyperOsInfo(versionName = "HyperOS 3.0", isInternational = false),
            ),
        ),
        pendingByStage = state.pendingByStage + mapOf(
            StageId.HYPEROS_PERMISSIONS to 640,
            StageId.HYPEROS_AUTOSTART to 87,
            StageId.HYPEROS_GRANT_RECORD to 112,
            StageId.HYPEROS_NOTIFICATION_DISPLAY to 214,
            StageId.HYPEROS_NETWORK to 0,
        ),
    )
}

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
        StageExecutionResult(
            stageId = StageId.NOTIFICATIONS,
            dryRun = true,
            elapsedMs = 240L,
            perUserMetrics = listOf(
                StageUserMetrics(
                    userId = 0,
                    packagesEvaluated = 380,
                    actionableCount = 0,
                    alreadyCleanCount = 380,
                ),
            ),
        ),
    ),
    appOpsFlushed = false,
    warnings = listOf("User 10 is locked; its packages were skipped."),
)
