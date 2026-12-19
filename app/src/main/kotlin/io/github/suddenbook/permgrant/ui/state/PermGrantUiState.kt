package io.github.suddenbook.permgrant.ui.state

import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate

/**
 * Immutable UI state snapshot shared across Control, Exclusions, and Report screens.
 *
 * @property rootState Current privileged RootService connection status (shape: scalar RootConnectionState, units: state union).
 * @property settings Persisted scope, stage switches, and dynamic color preference (shape: scalar PersistedAppSettings, units: settings record).
 * @property isRunning True while an Audit or Grant All pass is actively executing (shape: scalar Boolean, units: flag).
 * @property activeRunDryRun True if the active run is an audit, false if mutating grant (shape: scalar Boolean, units: flag).
 * @property progress Latest streaming stage progress or null when idle (shape: nullable scalar StageProgressUpdate, units: progress record).
 * @property latestReport Most recent completed audit or grant report (shape: nullable scalar BatchRunReport, units: report record).
 * @property pendingByStage Pending counts per stage populated by the latest audit (shape: map of StageId -> Int, units: pending count).
 * @property showHazardousOpsDialog True when the hazardous-ops confirmation AlertDialog is open (shape: scalar Boolean, units: flag).
 * @property exclusionQuery Current search query on the Exclusions screen (shape: scalar String, units: filter text).
 * @property exclusionFilter Active category filter chip on Exclusions (shape: scalar ExclusionsFilterMode, units: filter enum).
 * @property isLoadingApps True while exclusion candidates are loading (shape: scalar Boolean, units: flag).
 * @property filteredExclusionApps Visible filtered app list for Exclusions (shape: [N] ExclusionAppItem, units: app rows).
 * @property totalInstalledAppsCount Total deduplicated installed apps discovered (shape: scalar Int, units: packages).
 * @property statusBannerMessage Optional transient user-facing notice for Snackbar display (shape: nullable scalar String, units: display text).
 */
data class PermGrantUiState(
    val rootState: RootConnectionState = RootConnectionState.Checking,
    val settings: PersistedAppSettings = PersistedAppSettings(),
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
)
