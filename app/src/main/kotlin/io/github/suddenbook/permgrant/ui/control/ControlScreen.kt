package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.state.RootConnectionState

/**
 * Primary Control tab hosting root status, Grant All / Audit CTAs, scope chips, and 8 stage toggles.
 *
 * @param uiState Current immutable PermGrant UI state snapshot (shape: scalar PermGrantUiState, units: UI state).
 * @param contentPadding Scaffold inner padding applied as LazyColumn contentPadding (shape: scalar PaddingValues, units: dp).
 * @param onRetryRoot Callback re-checking root connection (shape: function () -> Unit, units: UI callback).
 * @param onGrantAll Callback launching mutating Grant All run (shape: function () -> Unit, units: UI callback).
 * @param onAudit Callback launching read-only Audit run (shape: function () -> Unit, units: UI callback).
 * @param onCancelRun Callback cancelling active run (shape: function () -> Unit, units: UI callback).
 * @param onToggleThirdParty Callback toggling third-party scope (shape: function () -> Unit, units: UI callback).
 * @param onToggleSystem Callback toggling system scope (shape: function () -> Unit, units: UI callback).
 * @param onToggleAllUsers Callback toggling multi-user scope (shape: function () -> Unit, units: UI callback).
 * @param onToggleStage Callback toggling one of the 8 stages (shape: function (StageId, Boolean) -> Unit, units: UI callback).
 * @param onToggleUndeclaredAppOps Callback toggling safe undeclared AppOps (shape: function (Boolean) -> Unit, units: UI callback).
 * @param onRequestHazardousAppOps Callback requesting hazardous AppOps override (shape: function (Boolean) -> Unit, units: UI callback).
 * @param onConfirmHazardousOps Callback confirming hazardous AppOps dialog (shape: function () -> Unit, units: UI callback).
 * @param onDismissHazardousOps Callback dismissing hazardous AppOps dialog (shape: function () -> Unit, units: UI callback).
 * @param modifier Optional Compose modifier (shape: scalar Modifier, units: layout modifier).
 */
@Composable
fun ControlScreen(
    uiState: PermGrantUiState,
    contentPadding: PaddingValues,
    onRetryRoot: () -> Unit,
    onGrantAll: () -> Unit,
    onAudit: () -> Unit,
    onCancelRun: () -> Unit,
    onToggleThirdParty: () -> Unit,
    onToggleSystem: () -> Unit,
    onToggleAllUsers: () -> Unit,
    onToggleStage: (StageId, Boolean) -> Unit,
    onToggleUndeclaredAppOps: (Boolean) -> Unit,
    onRequestHazardousAppOps: (Boolean) -> Unit,
    onConfirmHazardousOps: () -> Unit,
    onDismissHazardousOps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stages = uiState.settings.stages
    val anyStageEnabled = StageId.entries.any { stages.isStageEnabled(it) }
    val anyScopeEnabled = uiState.settings.scope.includeThirdParty || uiState.settings.scope.includeSystem
    val canExecute = uiState.rootState is RootConnectionState.Connected && anyStageEnabled && anyScopeEnabled
    val controlsEditable = !uiState.isRunning

    if (uiState.showHazardousOpsDialog) {
        HazardousOpsDialog(
            onConfirm = onConfirmHazardousOps,
            onDismiss = onDismissHazardousOps,
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            end = 16.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "root_banner", contentType = "banner") {
            RootStatusBanner(
                rootState = uiState.rootState,
                onRetry = onRetryRoot,
            )
        }

        item(key = "action_bar", contentType = "actions") {
            ActionBarSection(
                canExecute = canExecute,
                isRunning = uiState.isRunning,
                activeRunDryRun = uiState.activeRunDryRun,
                progress = uiState.progress,
                onGrantAll = onGrantAll,
                onAudit = onAudit,
                onCancel = onCancelRun,
            )
        }

        item(key = "scope_row", contentType = "scope") {
            ScopeFilterRow(
                scope = uiState.settings.scope,
                enabled = controlsEditable,
                onToggleThirdParty = onToggleThirdParty,
                onToggleSystem = onToggleSystem,
                onToggleAllUsers = onToggleAllUsers,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        item(key = "stages_header", contentType = "header") {
            Text(
                text = "Stages",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        items(
            items = StageId.entries,
            key = { it.name },
            contentType = { "stage_toggle" },
        ) { stageId ->
            StageToggleRow(
                title = stageId.displayName,
                supportingText = stageId.summary,
                checked = stages.isStageEnabled(stageId),
                enabled = controlsEditable,
                pendingCount = uiState.pendingByStage[stageId],
                cautionBadge = if (stageId == StageId.BATTERY_WHITELIST) "Battery impact" else null,
                onCheckedChange = { enabled -> onToggleStage(stageId, enabled) },
            )

            if (stageId == StageId.APP_OPS && stages.appOps) {
                StageToggleRow(
                    title = "Include safe permission-less AppOps",
                    supportingText = "Also grant non-permission ops (Query Packages, Media Write, Exempt from Suspension) to non-persistent apps",
                    checked = stages.includeUndeclaredAppOps,
                    enabled = controlsEditable,
                    onCheckedChange = onToggleUndeclaredAppOps,
                    modifier = Modifier.padding(start = 16.dp),
                )
                StageToggleRow(
                    title = "Include hazardous / system-altering ops",
                    supportingText = "LEGACY_STORAGE, NO_ISOLATED_STORAGE, MOCK_LOCATION, ACTIVATE_VPN, WRITE_SMS, PROJECT_MEDIA, COMPUTER_CONTROL (non-persistent apps only)",
                    checked = stages.includeHazardousAppOps,
                    enabled = controlsEditable,
                    cautionBadge = "Opt-in",
                    onCheckedChange = onRequestHazardousAppOps,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}
