package io.github.suddenbook.permgrant.ui.navigation

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.ui.state.ExclusionsFilterMode

/**
 * Everything the screens can ask for, as plain callbacks.
 *
 * The navigation shell depends on this instead of the ViewModel, so previews and tests can host it with state and
 * callbacks of their own.
 */
class PermGrantActions(
    val onRetryRoot: () -> Unit,
    val onReloadApps: () -> Unit,
    val onStartRun: (dryRun: Boolean) -> Unit,
    val onCancelRun: () -> Unit,
    val onUpdateScope: (transform: (GrantScopeConfig) -> GrantScopeConfig) -> Unit,
    val onToggleStage: (stageId: StageId, enabled: Boolean) -> Unit,
    val onToggleUndeclaredAppOps: (enabled: Boolean) -> Unit,
    val onRequestHazardousAppOps: (enabled: Boolean) -> Unit,
    val onConfirmHazardousOps: () -> Unit,
    val onDismissHazardousOps: () -> Unit,
    val onToggleSensitiveHyperOsSwitches: (enabled: Boolean) -> Unit,
    val onToggleNotificationSounds: (enabled: Boolean) -> Unit,
    val onFilterChange: (mode: ExclusionsFilterMode) -> Unit,
    val onToggleExclusion: (packageName: String) -> Unit,
    val onClearAllExclusions: () -> Unit,
    val onMessageShown: (messageId: Long) -> Unit,
    val onAcknowledgeSettingsReset: () -> Unit,
    val onCopyReport: (report: BatchRunReport) -> Unit,
    val onShareReport: (report: BatchRunReport) -> Unit,
)
