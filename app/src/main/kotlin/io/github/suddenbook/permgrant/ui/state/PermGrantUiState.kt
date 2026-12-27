package io.github.suddenbook.permgrant.ui.state

import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageId

/** Immutable UI state snapshot shared across Control, Exclusions, and Report screens. */
data class PermGrantUiState(
    val rootState: RootConnectionState = RootConnectionState.Checking,
    val settings: PersistedAppSettings = PersistedAppSettings(),
    val settingsLoaded: Boolean = false,
    val settingsResetPending: Boolean = false,
    val isRunning: Boolean = false,
    val activeRunDryRun: Boolean = true,
    val latestReport: BatchRunReport? = null,
    val pendingByStage: Map<StageId, Int> = emptyMap(),
    val showHazardousOpsDialog: Boolean = false,
    val exclusionFilter: ExclusionsFilterMode = ExclusionsFilterMode.ALL,
    val isLoadingApps: Boolean = false,
    val filteredExclusionApps: List<ExclusionAppItem> = emptyList(),
    val totalInstalledAppsCount: Int = 0,
    val userMessage: UserMessage? = null,
) {
    /** True once the root service has recognized HyperOS or MIUI. */
    val isHyperOs: Boolean
        get() = (rootState as? RootConnectionState.Connected)?.info?.hyperOs != null

    /** The stages the connected device can run; until a connection says otherwise, those that every device has. */
    val availableStages: List<StageId>
        get() = StageId.availableOn(isHyperOs)

    /**
     * Whether an audit or grant may start: root is connected, the stored settings are on screen and select
     * something to do, no run is under way, and the user is not still owed the news that the settings were reset.
     */
    val canExecute: Boolean
        get() = rootState is RootConnectionState.Connected &&
            settingsLoaded &&
            !settingsResetPending &&
            settings.isRunnableWith(availableStages) &&
            !isRunning
}
