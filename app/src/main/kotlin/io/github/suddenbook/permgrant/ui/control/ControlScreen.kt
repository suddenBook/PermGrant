package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.ui.layout.ScreenContentPadding
import io.github.suddenbook.permgrant.ui.layout.contentColumnWidth
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState

/** Primary Control tab hosting root status, Grant All / Audit CTAs, scope chips, and 8 stage toggles. */
@Composable
fun ControlScreen(
    uiState: PermGrantUiState,
    runProgress: () -> StageProgressUpdate?,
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
    val controlsEditable = !uiState.isRunning
    val listPadding = remember(contentPadding) { contentPadding + ScreenContentPadding }

    if (uiState.showHazardousOpsDialog) {
        HazardousOpsDialog(
            onConfirm = onConfirmHazardousOps,
            onDismiss = onDismissHazardousOps,
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = listPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "root_banner", contentType = "banner") {
            RootStatusBanner(
                rootState = uiState.rootState,
                onRetry = onRetryRoot,
                modifier = Modifier.contentColumnWidth(),
            )
        }

        item(key = "action_bar", contentType = "actions") {
            ActionBarSection(
                canExecute = uiState.canExecute,
                isRunning = uiState.isRunning,
                activeRunDryRun = uiState.activeRunDryRun,
                progress = runProgress,
                onGrantAll = onGrantAll,
                onAudit = onAudit,
                onCancel = onCancelRun,
                modifier = Modifier.contentColumnWidth(),
            )
        }

        item(key = "scope_row", contentType = "scope") {
            ScopeFilterRow(
                scope = uiState.settings.scope,
                enabled = controlsEditable,
                onToggleThirdParty = onToggleThirdParty,
                onToggleSystem = onToggleSystem,
                onToggleAllUsers = onToggleAllUsers,
                modifier = Modifier
                    .contentColumnWidth()
                    .padding(top = 4.dp),
            )
        }

        item(key = "stages_header", contentType = "header") {
            Text(
                text = "Stages",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .contentColumnWidth()
                    .padding(top = 8.dp)
                    .semantics { heading() },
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
                modifier = Modifier.contentColumnWidth(),
            )

            if (stageId == StageId.APP_OPS && stages.appOps) {
                StageToggleRow(
                    title = "Include safe permission-less AppOps",
                    supportingText = "Also grant non-permission ops (Query Packages, Media Write, Exempt from Suspension) to non-persistent apps",
                    checked = stages.includeUndeclaredAppOps,
                    enabled = controlsEditable,
                    onCheckedChange = onToggleUndeclaredAppOps,
                    modifier = Modifier
                        .contentColumnWidth()
                        .padding(start = 16.dp),
                )
                StageToggleRow(
                    title = "Include hazardous / system-altering ops",
                    supportingText = "LEGACY_STORAGE, NO_ISOLATED_STORAGE, MOCK_LOCATION, ACTIVATE_VPN, WRITE_SMS, PROJECT_MEDIA, COMPUTER_CONTROL (non-persistent apps only)",
                    checked = stages.includeHazardousAppOps,
                    enabled = controlsEditable,
                    cautionBadge = "Opt-in",
                    onCheckedChange = onRequestHazardousAppOps,
                    modifier = Modifier
                        .contentColumnWidth()
                        .padding(start = 16.dp),
                )
            }

            HorizontalDivider(
                modifier = Modifier.contentColumnWidth(),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
        }
    }
}
