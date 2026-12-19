package io.github.suddenbook.permgrant.ui.state

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate

/** Immutable UI state snapshot shared across Control, Exclusions, and Report screens. */
data class PermGrantUiState(
    val rootState: RootConnectionState = RootConnectionState.Checking,
    val settings: PersistedAppSettings = PersistedAppSettings(),
    val settingsLoaded: Boolean = false,
    val isRunning: Boolean = false,
    val activeRunDryRun: Boolean = true,
    val progress: StageProgressUpdate? = null,
    val latestReport: BatchRunReport? = null,
    val pendingByStage: Map<StageId, Int> = emptyMap(),
    val showHazardousOpsDialog: Boolean = false,
    val exclusionQuery: String = "",
    val exclusionFilter: ExclusionsFilterMode = ExclusionsFilterMode.ALL,
    val isLoadingApps: Boolean = false,
    val filteredExclusionApps: List<ExclusionAppItem> = emptyList(),
    val totalInstalledAppsCount: Int = 0,
    val statusBannerMessage: String? = null,
) {
    /**
     * Whether an audit or grant may start: root is connected, the stored settings are on screen and select
     * something to do, and no run is under way.
     */
    val canExecute: Boolean
        get() = rootState is RootConnectionState.Connected && settingsLoaded && settings.isRunnable && !isRunning
}
