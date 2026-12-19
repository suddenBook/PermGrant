package io.github.suddenbook.permgrant.ui.navigation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.github.suddenbook.permgrant.core.formatBatchRunReportText
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.ui.control.ControlScreen
import io.github.suddenbook.permgrant.ui.exclusions.ExclusionsScreen
import io.github.suddenbook.permgrant.ui.report.ReportScreen
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModel
import io.github.suddenbook.permgrant.ui.state.RootConnectionState
import kotlinx.coroutines.launch

/**
 * Top-level Material 3 edge-to-edge Scaffold hosting Navigation 3 routing across all three tabs.
 *
 * @param viewModel Shared PermGrantViewModel coordinating state across tabs (shape: scalar PermGrantViewModel, units: ViewModel).
 * @param modifier Optional Compose modifier (shape: scalar Modifier, units: layout modifier).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermGrantScaffold(
    viewModel: PermGrantViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(PermGrantDestination.Control)
    val currentDestination = (backStack.lastOrNull() as? PermGrantDestination)
        ?: PermGrantDestination.Control

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    val switchTab: (PermGrantDestination) -> Unit = { target ->
        if (currentDestination != target) {
            // Keep Control as the root destination so backStack is never empty and
            // predictive back from Exclusions/Report pops cleanly to Control.
            while (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
            if (backStack.isEmpty()) {
                backStack.add(PermGrantDestination.Control)
            }
            if (target != PermGrantDestination.Control) {
                backStack.add(target)
            }
            if (target == PermGrantDestination.Report) {
                snackbarHostState.currentSnackbarData?.dismiss()
            }
        }
    }

    LaunchedEffect(uiState.statusBannerMessage) {
        val message = uiState.statusBannerMessage ?: return@LaunchedEffect
        val offerReportAction = uiState.latestReport != null &&
            currentDestination != PermGrantDestination.Report
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (offerReportAction) "View" else null,
            withDismissAction = true,
        )
        viewModel.consumeStatusBannerMessage()
        if (result == SnackbarResult.ActionPerformed) {
            switchTab(PermGrantDestination.Report)
        }
    }

    val copyReport: (BatchRunReport) -> Unit = { report ->
        val text = formatBatchRunReportText(report)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("PermGrant Report", text))
        coroutineScope.launch {
            snackbarHostState.showSnackbar("Report copied to clipboard")
        }
    }

    val shareReport: (BatchRunReport) -> Unit = { report ->
        val text = formatBatchRunReportText(report)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "PermGrant Report")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share PermGrant report"))
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (currentDestination) {
                            PermGrantDestination.Control -> "PermGrant"
                            PermGrantDestination.Exclusions -> "Exclusions"
                            PermGrantDestination.Report -> "Report"
                        },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentDestination == PermGrantDestination.Control,
                    onClick = { switchTab(PermGrantDestination.Control) },
                    icon = { Icon(imageVector = Icons.Outlined.Tune, contentDescription = null) },
                    label = { Text("Control") },
                )
                NavigationBarItem(
                    selected = currentDestination == PermGrantDestination.Exclusions,
                    onClick = { switchTab(PermGrantDestination.Exclusions) },
                    icon = { Icon(imageVector = Icons.Outlined.Block, contentDescription = null) },
                    label = { Text("Exclusions") },
                )
                NavigationBarItem(
                    selected = currentDestination == PermGrantDestination.Report,
                    onClick = { switchTab(PermGrantDestination.Report) },
                    icon = { Icon(imageVector = Icons.Outlined.Assessment, contentDescription = null) },
                    label = { Text("Report") },
                )
            }
        },
    ) { innerPadding ->
        val canRunAudit = uiState.rootState is RootConnectionState.Connected &&
            !uiState.isRunning &&
            (uiState.settings.scope.includeThirdParty || uiState.settings.scope.includeSystem) &&
            StageId.entries.any { uiState.settings.stages.isStageEnabled(it) }

        NavDisplay(
            backStack = backStack,
            onBack = {
                if (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            entryProvider = entryProvider {
                entry<PermGrantDestination.Control> {
                    ControlScreen(
                        uiState = uiState,
                        contentPadding = innerPadding,
                        onRetryRoot = viewModel::refreshRootEnvironment,
                        onGrantAll = { viewModel.startBatchRun(dryRun = false) },
                        onAudit = { viewModel.startBatchRun(dryRun = true) },
                        onCancelRun = viewModel::cancelActiveRun,
                        onToggleThirdParty = {
                            viewModel.updateScope { it.copy(includeThirdParty = !it.includeThirdParty) }
                        },
                        onToggleSystem = {
                            viewModel.updateScope { it.copy(includeSystem = !it.includeSystem) }
                        },
                        onToggleAllUsers = {
                            viewModel.updateScope { it.copy(allRunningUsers = !it.allRunningUsers) }
                        },
                        onToggleStage = viewModel::setStageEnabled,
                        onToggleUndeclaredAppOps = viewModel::setIncludeUndeclaredAppOps,
                        onRequestHazardousAppOps = viewModel::requestHazardousAppOpsToggle,
                        onConfirmHazardousOps = viewModel::confirmHazardousAppOpsEnabled,
                        onDismissHazardousOps = viewModel::dismissHazardousOpsDialog,
                    )
                }

                entry<PermGrantDestination.Exclusions> {
                    ExclusionsScreen(
                        uiState = uiState,
                        contentPadding = innerPadding,
                        onQueryChange = viewModel::updateExclusionQuery,
                        onFilterChange = viewModel::updateExclusionFilter,
                        onToggleExclusion = viewModel::togglePackageExclusion,
                        onClearAllExclusions = viewModel::clearAllExclusions,
                        onReloadApps = viewModel::loadExclusionCandidates,
                    )
                }

                entry<PermGrantDestination.Report> {
                    ReportScreen(
                        report = uiState.latestReport,
                        contentPadding = innerPadding,
                        canRunAudit = canRunAudit,
                        onRunAuditFromEmpty = {
                            switchTab(PermGrantDestination.Control)
                            viewModel.startBatchRun(dryRun = true)
                        },
                        onCopyReport = copyReport,
                        onShareReport = shareReport,
                    )
                }
            },
        )
    }
}
