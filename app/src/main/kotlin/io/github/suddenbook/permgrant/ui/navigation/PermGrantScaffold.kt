package io.github.suddenbook.permgrant.ui.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.ui.control.ControlScreen
import io.github.suddenbook.permgrant.ui.control.SettingsResetDialog
import io.github.suddenbook.permgrant.ui.exclusions.ExclusionsScreen
import io.github.suddenbook.permgrant.ui.report.ReportScreen
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState

/**
 * The frame of the app: a navigation bar or rail chosen from the window size, the top bar, the snackbar and the
 * screen of the selected tab.
 *
 * A tab keeps its saveable state, such as scroll positions, while another tab is on screen. System back leads from
 * Exclusions and Report to Control and leaves the app from there.
 */
@Composable
fun PermGrantScaffold(
    uiState: PermGrantUiState,
    runProgress: () -> StageProgressUpdate?,
    exclusionQuery: TextFieldState,
    actions: PermGrantActions,
    modifier: Modifier = Modifier,
    navigationSuiteType: NavigationSuiteType =
        NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2()),
) {
    var selectedTab by rememberSaveable { mutableStateOf(PermGrantTab.Control) }
    val tabStates = rememberSaveableStateHolder()
    val snackbarHostState = remember { SnackbarHostState() }

    val selectTab: (PermGrantTab) -> Unit = { tab ->
        if (tab == PermGrantTab.Report && selectedTab != tab) {
            // Whatever message is on screen may be offering the way to the tab that opens now.
            snackbarHostState.currentSnackbarData?.dismiss()
        }
        selectedTab = tab
    }

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = selectedTab != PermGrantTab.Control,
        onBackCompleted = { selectTab(PermGrantTab.Control) },
    )

    val message = uiState.userMessage
    val onMessageShown by rememberUpdatedState(actions.onMessageShown)
    LaunchedEffect(message?.id) {
        if (message == null) return@LaunchedEffect
        val offerReport = uiState.latestReport != null && selectedTab != PermGrantTab.Report
        val result = snackbarHostState.showSnackbar(
            message = message.text,
            actionLabel = if (offerReport) "View" else null,
            withDismissAction = true,
            // Stated here because a snackbar with an action would otherwise stay until it is dismissed.
            duration = if (offerReport) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        onMessageShown(message.id)
        if (result == SnackbarResult.ActionPerformed) {
            selectTab(PermGrantTab.Report)
        }
    }

    if (uiState.settingsResetPending) {
        SettingsResetDialog(onAcknowledge = actions.onAcknowledgeSettingsReset)
    }

    NavigationSuiteScaffold(
        navigationItems = {
            for (tab in PermGrantTab.entries) {
                NavigationSuiteItem(
                    selected = tab == selectedTab,
                    onClick = { selectTab(tab) },
                    icon = { Icon(painter = painterResource(tab.icon), contentDescription = null) },
                    label = { Text(tab.label) },
                    navigationSuiteType = navigationSuiteType,
                )
            }
        },
        modifier = modifier,
        navigationSuiteType = navigationSuiteType,
    ) {
        Scaffold(
            topBar = { TopAppBar(title = { Text(selectedTab.title) }) },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { innerPadding ->
            tabStates.SaveableStateProvider(selectedTab) {
                TabContent(
                    tab = selectedTab,
                    uiState = uiState,
                    runProgress = runProgress,
                    exclusionQuery = exclusionQuery,
                    actions = actions,
                    contentPadding = innerPadding,
                    onSelectTab = selectTab,
                )
            }
        }
    }
}

/** The screen of one tab, fed from the shared state and wired to the actions. */
@Composable
private fun TabContent(
    tab: PermGrantTab,
    uiState: PermGrantUiState,
    runProgress: () -> StageProgressUpdate?,
    exclusionQuery: TextFieldState,
    actions: PermGrantActions,
    contentPadding: PaddingValues,
    onSelectTab: (PermGrantTab) -> Unit,
) {
    // The screens pad their content themselves; consuming the padding here keeps the keyboard inset from being
    // counted on top of it.
    val modifier = Modifier.consumeWindowInsets(contentPadding)
    when (tab) {
        PermGrantTab.Control -> ControlScreen(
            uiState = uiState,
            runProgress = runProgress,
            contentPadding = contentPadding,
            onRetryRoot = actions.onRetryRoot,
            onGrantAll = { actions.onStartRun(false) },
            onAudit = { actions.onStartRun(true) },
            onCancelRun = actions.onCancelRun,
            onToggleThirdParty = { actions.onUpdateScope { it.copy(includeThirdParty = !it.includeThirdParty) } },
            onToggleSystem = { actions.onUpdateScope { it.copy(includeSystem = !it.includeSystem) } },
            onToggleAllUsers = { actions.onUpdateScope { it.copy(allRunningUsers = !it.allRunningUsers) } },
            onToggleStage = actions.onToggleStage,
            onToggleUndeclaredAppOps = actions.onToggleUndeclaredAppOps,
            onRequestHazardousAppOps = actions.onRequestHazardousAppOps,
            onConfirmHazardousOps = actions.onConfirmHazardousOps,
            onDismissHazardousOps = actions.onDismissHazardousOps,
            onToggleSensitiveHyperOsSwitches = actions.onToggleSensitiveHyperOsSwitches,
            onToggleNotificationSounds = actions.onToggleNotificationSounds,
            modifier = modifier,
        )

        PermGrantTab.Exclusions -> ExclusionsScreen(
            uiState = uiState,
            queryState = exclusionQuery,
            contentPadding = contentPadding,
            onFilterChange = actions.onFilterChange,
            onToggleExclusion = actions.onToggleExclusion,
            onClearAllExclusions = actions.onClearAllExclusions,
            onReloadApps = actions.onReloadApps,
            modifier = modifier,
        )

        PermGrantTab.Report -> ReportScreen(
            report = uiState.latestReport,
            contentPadding = contentPadding,
            canRunAudit = uiState.canExecute,
            onRunAuditFromEmpty = {
                onSelectTab(PermGrantTab.Control)
                actions.onStartRun(true)
            },
            onCopyReport = actions.onCopyReport,
            onShareReport = actions.onShareReport,
            modifier = modifier,
        )
    }
}
