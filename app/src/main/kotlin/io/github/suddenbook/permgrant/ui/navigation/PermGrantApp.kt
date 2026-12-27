package io.github.suddenbook.permgrant.ui.navigation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suddenbook.permgrant.core.formatBatchRunReportText
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModel

/**
 * Connects the ViewModel to the navigation shell: its state goes in, and what the screens ask for comes back as
 * calls on it.
 */
@Composable
fun PermGrantApp(
    viewModel: PermGrantViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val runProgress = viewModel.runProgress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val actions = remember(viewModel, context) {
        PermGrantActions(
            onRetryRoot = viewModel::refreshRootEnvironment,
            onReloadApps = viewModel::loadExclusionCandidates,
            onStartRun = viewModel::startBatchRun,
            onCancelRun = viewModel::cancelActiveRun,
            onUpdateScope = viewModel::updateScope,
            onToggleStage = viewModel::setStageEnabled,
            onToggleUndeclaredAppOps = viewModel::setIncludeUndeclaredAppOps,
            onRequestHazardousAppOps = viewModel::requestHazardousAppOpsToggle,
            onConfirmHazardousOps = viewModel::confirmHazardousAppOpsEnabled,
            onDismissHazardousOps = viewModel::dismissHazardousOpsDialog,
            onToggleSensitiveHyperOsSwitches = viewModel::setIncludeSensitiveHyperOsSwitches,
            onToggleNotificationSounds = viewModel::setIncludeNotificationSounds,
            onFilterChange = viewModel::updateExclusionFilter,
            onToggleExclusion = viewModel::togglePackageExclusion,
            onClearAllExclusions = viewModel::clearAllExclusions,
            onMessageShown = viewModel::consumeUserMessage,
            onAcknowledgeSettingsReset = viewModel::acknowledgeSettingsReset,
            onCopyReport = { report -> copyReport(context, report) },
            onShareReport = { report -> shareReport(context, report) },
        )
    }

    PermGrantScaffold(
        uiState = uiState,
        // The progress changes several times a second, so it is read where it is drawn and nowhere above.
        runProgress = { runProgress.value },
        exclusionQuery = viewModel.exclusionQuery,
        actions = actions,
        modifier = modifier,
    )
}

/** Puts the report text on the clipboard; the system shows its own confirmation. */
private fun copyReport(context: Context, report: BatchRunReport) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("PermGrant Report", formatBatchRunReportText(report)))
}

private fun shareReport(context: Context, report: BatchRunReport) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "PermGrant Report")
        putExtra(Intent.EXTRA_TEXT, formatBatchRunReportText(report))
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share PermGrant report"))
}
