package io.github.suddenbook.permgrant.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.suddenbook.permgrant.data.RootSessionRepository
import io.github.suddenbook.permgrant.data.SettingsRepository
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Shared ViewModel coordinating persisted settings, RootService lifecycle, batch runs, and exclusions.
 */
class PermGrantViewModel(
    private val rootSessionRepository: RootSessionRepository,
    private val settingsRepository: SettingsRepository,
    private val resolveAppLabels: suspend (List<String>) -> Map<String, String>,
    private val cleanupScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel() {
    private val _uiState = MutableStateFlow(PermGrantUiState())

    /** Observed immutable UI state stream for all three top-level tabs. */
    val uiState: StateFlow<PermGrantUiState> = _uiState.asStateFlow()

    private var cachedCandidates: List<ExclusionAppCandidate> = emptyList()
    private var cachedLabels: Map<String, String> = emptyMap()

    init {
        observeSettings()
        refreshRootEnvironment()
    }

    /**
     * Re-checks root availability and binds to PermGrantRootService off the main thread.
     */
    fun refreshRootEnvironment() {
        viewModelScope.launch {
            _uiState.update { it.copy(rootState = RootConnectionState.Checking) }
            val result = rootSessionRepository.connectAndInspect()
            result.fold(
                onSuccess = { info ->
                    val state = if (info.isRootAvailable) {
                        RootConnectionState.Connected(info)
                    } else {
                        RootConnectionState.Unavailable("Root process did not elevate to uid 0 (got uid ${info.uid}).")
                    }
                    _uiState.update { it.copy(rootState = state) }
                    if (info.isRootAvailable && cachedCandidates.isEmpty()) {
                        loadExclusionCandidates()
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            rootState = RootConnectionState.Unavailable(
                                err.message ?: "Unable to connect to RootService.",
                            ),
                        )
                    }
                },
            )
        }
    }

    /**
     * Loads deduplicated installed-app candidates from RootService and resolves display labels.
     */
    fun loadExclusionCandidates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = true) }
            val result = rootSessionRepository.listExclusionCandidates()
            result.fold(
                onSuccess = { candidates ->
                    cachedCandidates = candidates
                    cachedLabels = runCatching {
                        resolveAppLabels(candidates.map { it.packageName })
                    }.getOrDefault(emptyMap())
                    _uiState.update { current ->
                        current.copy(
                            isLoadingApps = false,
                            totalInstalledAppsCount = candidates.size,
                            filteredExclusionApps = computeFilteredExclusionApps(
                                candidates = cachedCandidates,
                                labels = cachedLabels,
                                excludedPackages = current.settings.scope.excludedPackages,
                                query = current.exclusionQuery,
                                filterMode = current.exclusionFilter,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingApps = false,
                            statusBannerMessage = err.message ?: "Could not load installed apps.",
                        )
                    }
                },
            )
        }
    }

    /** Starts either a read-only audit (dry run) or a mutating batch permission grant execution. */
    fun startBatchRun(dryRun: Boolean) {
        val snapshot = _uiState.value
        if (!snapshot.canExecute) return

        val config = RunConfiguration(
            scope = snapshot.settings.scope,
            stages = snapshot.settings.stages,
            dryRun = dryRun,
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    activeRunDryRun = dryRun,
                    progress = null,
                    statusBannerMessage = null,
                )
            }

            val result = rootSessionRepository.executeRun(
                config = config,
                onProgress = { progress ->
                    _uiState.update { current -> current.copy(progress = progress) }
                },
            )

            result.fold(
                onSuccess = { report ->
                    val updatedPending = if (report.dryRun) {
                        report.stageResults.associate { stage -> stage.stageId to stage.totalActionable() }
                    } else {
                        emptyMap()
                    }
                    val totalActionable = report.stageResults.sumOf { it.totalActionable() }
                    val totalFailed = report.stageResults.sumOf { it.totalFailed() }
                    val summaryMessage = when {
                        report.cancelled -> "Run cancelled."
                        report.dryRun -> "Audit complete: $totalActionable pending items across ${report.userIds.size} user(s)."
                        totalFailed > 0 -> "Grant complete: $totalActionable updated, $totalFailed failed."
                        else -> "Grant complete: $totalActionable updated with 0 failures."
                    }
                    _uiState.update {
                        it.copy(
                            isRunning = false,
                            progress = null,
                            latestReport = report,
                            pendingByStage = updatedPending,
                            statusBannerMessage = summaryMessage,
                        )
                    }
                },
                onFailure = { err ->
                    val message = err.message ?: "Execution failed."
                    val lostRoot = err is android.os.DeadObjectException ||
                        err.cause is android.os.DeadObjectException ||
                        message.contains("RootService", ignoreCase = true) ||
                        message.contains("Root access unavailable", ignoreCase = true)
                    _uiState.update {
                        it.copy(
                            isRunning = false,
                            progress = null,
                            rootState = if (lostRoot) {
                                RootConnectionState.Unavailable(message)
                            } else {
                                it.rootState
                            },
                            statusBannerMessage = message,
                        )
                    }
                },
            )
        }
    }

    /**
     * Signals the active root run to stop cooperatively at the next package boundary.
     */
    fun cancelActiveRun() {
        viewModelScope.launch {
            rootSessionRepository.cancelActiveRun()
        }
    }

    /** Changes the stored scope (third-party, system, all running users); the transform sees the stored value. */
    fun updateScope(transform: (GrantScopeConfig) -> GrantScopeConfig) {
        changeSettings { it.copy(scope = transform(it.scope)) }
    }

    /** Switches one stage on or off. */
    fun setStageEnabled(stageId: StageId, enabled: Boolean) {
        changeSettings { it.copy(stages = it.stages.withStage(stageId, enabled)) }
    }

    /** Toggles whether Stage 2 grants safe non-declared AppOps in addition to declared ones. */
    fun setIncludeUndeclaredAppOps(enabled: Boolean) {
        changeSettings { it.copy(stages = it.stages.copy(includeUndeclaredAppOps = enabled)) }
    }

    /** Requests enabling or disabling the hazardous AppOps override; enabling opens the confirmation dialog first. */
    fun requestHazardousAppOpsToggle(enabled: Boolean) {
        if (enabled) {
            _uiState.update { it.copy(showHazardousOpsDialog = true) }
        } else {
            setIncludeHazardousAppOps(false)
        }
    }

    /**
     * Confirms enabling the hazardous AppOps override after the user acknowledges the warning dialog.
     */
    fun confirmHazardousAppOpsEnabled() {
        _uiState.update { it.copy(showHazardousOpsDialog = false) }
        setIncludeHazardousAppOps(true)
    }

    /**
     * Dismisses the hazardous AppOps warning dialog without enabling hazardous ops.
     */
    fun dismissHazardousOpsDialog() {
        _uiState.update { it.copy(showHazardousOpsDialog = false) }
    }

    /** Updates the search query filtering packages on the Exclusions screen. */
    fun updateExclusionQuery(query: String) {
        _uiState.update { current ->
            current.copy(
                exclusionQuery = query,
                filteredExclusionApps = computeFilteredExclusionApps(
                    candidates = cachedCandidates,
                    labels = cachedLabels,
                    excludedPackages = current.settings.scope.excludedPackages,
                    query = query,
                    filterMode = current.exclusionFilter,
                ),
            )
        }
    }

    /** Updates the category filter chip on the Exclusions screen. */
    fun updateExclusionFilter(mode: ExclusionsFilterMode) {
        _uiState.update { current ->
            current.copy(
                exclusionFilter = mode,
                filteredExclusionApps = computeFilteredExclusionApps(
                    candidates = cachedCandidates,
                    labels = cachedLabels,
                    excludedPackages = current.settings.scope.excludedPackages,
                    query = current.exclusionQuery,
                    filterMode = mode,
                ),
            )
        }
    }

    /** Adds or removes a package from the persisted exclusion list. */
    fun togglePackageExclusion(packageName: String) {
        changeSettings { it.copy(scope = it.scope.withExclusionToggled(packageName)) }
    }

    /**
     * Clears every saved package exclusion.
     */
    fun clearAllExclusions() {
        changeSettings { it.copy(scope = it.scope.copy(excludedPackages = emptySet())) }
    }

    /**
     * Clears the transient status Snackbar message after display.
     */
    fun consumeStatusBannerMessage() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    override fun onCleared() {
        cleanupScope.launch { rootSessionRepository.disconnect() }
    }

    private fun setIncludeHazardousAppOps(enabled: Boolean) {
        changeSettings { it.copy(stages = it.stages.copy(includeHazardousAppOps = enabled)) }
    }

    /**
     * Sends one change to the settings store.
     *
     * The store applies the transform to the value it holds, so changes issued in quick succession build on each
     * other instead of on the copy the screen happened to show.
     */
    private fun changeSettings(transform: (PersistedAppSettings) -> PersistedAppSettings) {
        viewModelScope.launch {
            try {
                settingsRepository.update(transform)
            } catch (error: IOException) {
                val detail = error.message?.let { ": $it" }.orEmpty()
                _uiState.update { it.copy(statusBannerMessage = "Could not save settings$detail") }
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settings.collect { persisted: PersistedAppSettings ->
                _uiState.update { current ->
                    val runConfigChanged =
                        current.settings.scope != persisted.scope ||
                            current.settings.stages != persisted.stages
                    current.copy(
                        settings = persisted,
                        settingsLoaded = true,
                        pendingByStage = if (runConfigChanged) emptyMap() else current.pendingByStage,
                        filteredExclusionApps = computeFilteredExclusionApps(
                            candidates = cachedCandidates,
                            labels = cachedLabels,
                            excludedPackages = persisted.scope.excludedPackages,
                            query = current.exclusionQuery,
                            filterMode = current.exclusionFilter,
                        ),
                    )
                }
            }
        }
    }

    companion object {
        /** Filters and sorts exclusion app candidates by category chip and case-insensitive search query. */
        internal fun computeFilteredExclusionApps(
            candidates: List<ExclusionAppCandidate>,
            labels: Map<String, String>,
            excludedPackages: Set<String>,
            query: String,
            filterMode: ExclusionsFilterMode,
        ): List<ExclusionAppItem> {
            val trimmed = query.trim().lowercase()
            return candidates.asSequence()
                .map { candidate ->
                    val label = labels[candidate.packageName] ?: candidate.packageName
                    ExclusionAppItem(
                        packageName = candidate.packageName,
                        displayLabel = label,
                        isSystemApp = candidate.isSystemApp,
                        userIds = candidate.userIds,
                        isExcluded = candidate.packageName in excludedPackages,
                    )
                }
                .filter { item ->
                    when (filterMode) {
                        ExclusionsFilterMode.ALL -> true
                        ExclusionsFilterMode.THIRD_PARTY -> !item.isSystemApp
                        ExclusionsFilterMode.SYSTEM -> item.isSystemApp
                        ExclusionsFilterMode.EXCLUDED -> item.isExcluded
                    }
                }
                .filter { item ->
                    trimmed.isEmpty() ||
                        item.displayLabel.lowercase().contains(trimmed) ||
                        item.packageName.lowercase().contains(trimmed)
                }
                .sortedWith(
                    compareByDescending<ExclusionAppItem> { it.isExcluded }
                        .thenBy { it.displayLabel.lowercase() }
                        .thenBy { it.packageName },
                )
                .toList()
        }
    }
}
