package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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

/** Primary Control tab hosting root status, Grant All / Audit CTAs, scope chips, and the device's stage toggles. */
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
    onToggleSensitiveHyperOsSwitches: (Boolean) -> Unit,
    onToggleNotificationSounds: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val controlsEditable = !uiState.isRunning
    val listPadding = remember(contentPadding) { contentPadding + ScreenContentPadding }
    val (hyperOsStages, androidStages) = uiState.availableStages.partition { it.isHyperOsOnly }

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

        val stageControls: @Composable (StageId) -> Unit = { stageId ->
            StageControls(
                stageId = stageId,
                uiState = uiState,
                onToggleStage = onToggleStage,
                onToggleUndeclaredAppOps = onToggleUndeclaredAppOps,
                onRequestHazardousAppOps = onRequestHazardousAppOps,
                onToggleSensitiveHyperOsSwitches = onToggleSensitiveHyperOsSwitches,
                onToggleNotificationSounds = onToggleNotificationSounds,
            )
        }
        stageGroup(title = "Stages", stageIds = androidStages, stageControls = stageControls)
        if (hyperOsStages.isNotEmpty()) {
            stageGroup(
                title = "HyperOS and MIUI (experimental)",
                note = "Built from Xiaomi's firmware and not yet tried on a device. " +
                    "Please share your report on GitHub.",
                stageIds = hyperOsStages,
                stageControls = stageControls,
            )
        }
    }
}

/** Adds a titled group of stages to the list, with a note below the title where there is something to say about it. */
private fun LazyListScope.stageGroup(
    title: String,
    stageIds: List<StageId>,
    stageControls: @Composable (StageId) -> Unit,
    note: String? = null,
) {
    item(key = "header_$title", contentType = "header") {
        Column(
            modifier = Modifier
                .contentColumnWidth()
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    items(
        items = stageIds,
        key = { it.name },
        contentType = { "stage_toggle" },
    ) { stageId -> stageControls(stageId) }
}

/** The switch of one stage and, while the stage is on, the switches below it that decide how far it goes. */
@Composable
private fun StageControls(
    stageId: StageId,
    uiState: PermGrantUiState,
    onToggleStage: (StageId, Boolean) -> Unit,
    onToggleUndeclaredAppOps: (Boolean) -> Unit,
    onRequestHazardousAppOps: (Boolean) -> Unit,
    onToggleSensitiveHyperOsSwitches: (Boolean) -> Unit,
    onToggleNotificationSounds: (Boolean) -> Unit,
) {
    val stages = uiState.settings.stages
    val controlsEditable = !uiState.isRunning
    StageToggleRow(
        title = stageId.displayName,
        supportingText = stageId.summaryOn(uiState.isHyperOs),
        checked = stages.isStageEnabled(stageId),
        enabled = controlsEditable,
        pendingCount = uiState.pendingByStage[stageId],
        cautionBadge = if (stageId in STAGES_WITH_BATTERY_IMPACT) "Battery impact" else null,
        onCheckedChange = { enabled -> onToggleStage(stageId, enabled) },
        modifier = Modifier.contentColumnWidth(),
    )

    if (stages.isStageEnabled(stageId)) {
        when (stageId) {
            StageId.APP_OPS -> {
                SubSwitchRow(
                    title = "Include safe permission-less AppOps",
                    supportingText = "Also grant non-permission ops (Query Packages, Media Write, Exempt from Suspension) to non-persistent apps",
                    checked = stages.includeUndeclaredAppOps,
                    enabled = controlsEditable,
                    onCheckedChange = onToggleUndeclaredAppOps,
                )
                SubSwitchRow(
                    title = "Include hazardous / system-altering ops",
                    supportingText = "LEGACY_STORAGE, NO_ISOLATED_STORAGE, MOCK_LOCATION, ACTIVATE_VPN, WRITE_SMS, PROJECT_MEDIA, COMPUTER_CONTROL (non-persistent apps only)",
                    checked = stages.includeHazardousAppOps,
                    enabled = controlsEditable,
                    cautionBadge = "Opt-in",
                    onCheckedChange = onRequestHazardousAppOps,
                )
            }
            StageId.HYPEROS_PERMISSIONS -> SubSwitchRow(
                title = "Include sensitive switches",
                supportingText = "Messages with verification codes, sending MMS, which can cost money, " +
                    "and the advertising ID",
                checked = stages.includeSensitiveHyperOsSwitches,
                enabled = controlsEditable,
                onCheckedChange = onToggleSensitiveHyperOsSwitches,
            )
            StageId.HYPEROS_NOTIFICATION_DISPLAY -> SubSwitchRow(
                title = "Include sound and vibration",
                supportingText = "Notifications may also sound and vibrate. Channels an app made silent stay silent",
                checked = stages.includeNotificationSounds,
                enabled = controlsEditable,
                onCheckedChange = onToggleNotificationSounds,
            )
            else -> Unit
        }
    }

    HorizontalDivider(
        modifier = Modifier.contentColumnWidth(),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )
}

/** A switch that belongs to the stage above it, set off by an indent. */
@Composable
private fun SubSwitchRow(
    title: String,
    supportingText: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    cautionBadge: String? = null,
) {
    StageToggleRow(
        title = title,
        supportingText = supportingText,
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
        cautionBadge = cautionBadge,
        modifier = Modifier
            .contentColumnWidth()
            .padding(start = 16.dp),
    )
}

private val STAGES_WITH_BATTERY_IMPACT = setOf(StageId.BATTERY_WHITELIST, StageId.HYPEROS_BATTERY)
