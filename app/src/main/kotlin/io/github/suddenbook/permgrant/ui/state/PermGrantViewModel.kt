package io.github.suddenbook.permgrant.ui.state

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.data.RootSession
import io.github.suddenbook.permgrant.data.RunState
import io.github.suddenbook.permgrant.data.SettingsRepository
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.ExclusionAppCandidate
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Turns the settings store and the root session into one UI state and sends user actions back to them.
 *
 * The state is derived, not edited in place: settings come from the store, connection and run from the session,
 * and only what belongs to the screens themselves is kept here.
 */
class PermGrantViewModel(
    private val session: RootSession,
    private val settingsRepository: SettingsRepository,
    private val resolveAppLabels: suspend (List<String>) -> Map<String, String>,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val local = MutableStateFlow(LocalState())
    private val catalog = MutableStateFlow(ExclusionCatalog.Empty)

    /** The stored settings; null until the store has delivered them for the first time. */
    private val settings: StateFlow<PersistedAppSettings?> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var lastMessageId = 0L
    private var startJob: Job? = null
    private var loadJob: Job? = null

    /** Search text of the Exclusions screen; the text field edits it directly. */
    val exclusionQuery = TextFieldState()

    /** Progress of the active run, kept out of [uiState] so its frequent updates redraw only what shows them. */
    val runProgress: StateFlow<StageProgressUpdate?> = session.progress

    /** The apps the Exclusions screen lists, filtered and ordered off the main thread. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val exclusionList: StateFlow<ExclusionList> = combine(
        snapshotFlow { exclusionQuery.text.toString() },
        local.map { it.exclusionFilter }.distinctUntilChanged(),
        catalog,
        settings.map { it?.scope?.excludedPackages.orEmpty() }.distinctUntilChanged(),
    ) { query, filter, apps, excludedPackages -> ExclusionListRequest(query, filter, apps, excludedPackages) }
        .mapLatest { request ->
            ExclusionList(
                items = request.apps.filter(request.query, request.filter, request.excludedPackages),
                total = request.apps.size,
            )
        }
        .flowOn(defaultDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ExclusionList())

    /** Observed immutable UI state stream for all three top-level tabs. */
    val uiState: StateFlow<PermGrantUiState> = combine(
        settings,
        session.connection,
        session.run,
        local,
        exclusionList,
    ) { stored, connection, run, own, apps ->
        PermGrantUiState(
            rootState = connection,
            settings = stored ?: PersistedAppSettings(),
            settingsLoaded = stored != null,
            settingsResetPending = own.settingsResetPending,
            isRunning = run is RunState.Running,
            activeRunDryRun = (run as? RunState.Running)?.dryRun ?: true,
            latestReport = own.latestReport,
            pendingByStage = own.pendingByStage,
            showHazardousOpsDialog = own.showHazardousOpsDialog,
            exclusionFilter = own.exclusionFilter,
            isLoadingApps = own.isLoadingApps,
            filteredExclusionApps = apps.items,
            totalInstalledAppsCount = apps.total,
            userMessage = own.userMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PermGrantUiState())

    init {
        session.attach()
        session.connect()
        viewModelScope.launch { session.run.collect(::onRunStateChanged) }
        viewModelScope.launch {
            session.connection.collect { connection ->
                if (connection is RootConnectionState.Connected && catalog.value.isEmpty) loadExclusionCandidates()
            }
        }
        viewModelScope.launch {
            settingsRepository.wasReset.collect { reset ->
                local.update { state -> state.copy(settingsResetPending = reset) }
            }
        }
        viewModelScope.launch {
            // Audit badges describe the settings they were counted under, so any later change makes them stale.
            settings.filterNotNull().drop(1).collect {
                local.update { state -> state.copy(pendingByStage = emptyMap()) }
            }
        }
    }

    /** Probes for root and binds the root service again; the action behind Retry. */
    fun refreshRootEnvironment() {
        session.connect()
    }

    /**
     * Loads deduplicated installed-app candidates from RootService and resolves display labels.
     */
    fun loadExclusionCandidates() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            local.update { it.copy(isLoadingApps = true) }
            try {
                session.loadExclusionCandidates().fold(
                    onSuccess = { candidates -> catalog.value = buildCatalog(candidates) },
                    onFailure = { error -> showMessage(error.message ?: "Could not load installed apps.") },
                )
            } finally {
                local.update { it.copy(isLoadingApps = false) }
            }
        }
    }

    /** Starts either a read-only audit (dry run) or a mutating batch permission grant execution. */
    fun startBatchRun(dryRun: Boolean) {
        if (!uiState.value.canExecute || startJob?.isActive == true) return
        startJob = viewModelScope.launch {
            // The store queues an update that changes nothing behind every change already issued, so what it
            // returns includes changes the screen has not caught up with yet.
            val stored = try {
                settingsRepository.update { it }
            } catch (error: IOException) {
                showMessage(describe("Could not read settings, so nothing was started", error))
                return@launch
            }
            if (!stored.isRunnableWith(uiState.value.availableStages)) return@launch
            local.update { it.copy(userMessage = null) }
            session.startRun(RunConfiguration(scope = stored.scope, stages = stored.stages, dryRun = dryRun))
        }
    }

    /**
     * Signals the active root run to stop cooperatively at the next package boundary.
     */
    fun cancelActiveRun() {
        // A run that is still waiting for its settings has not reached the session and must not get there.
        startJob?.cancel()
        session.cancelRun()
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

    /** Toggles whether the HyperOS permissions stage opens the sensitive switches too. */
    fun setIncludeSensitiveHyperOsSwitches(enabled: Boolean) {
        changeSettings { it.copy(stages = it.stages.copy(includeSensitiveHyperOsSwitches = enabled)) }
    }

    /** Toggles whether the notification display stage covers sound and vibration too. */
    fun setIncludeNotificationSounds(enabled: Boolean) {
        changeSettings { it.copy(stages = it.stages.copy(includeNotificationSounds = enabled)) }
    }

    /** Requests enabling or disabling the hazardous AppOps override; enabling opens the confirmation dialog first. */
    fun requestHazardousAppOpsToggle(enabled: Boolean) {
        if (enabled) {
            local.update { it.copy(showHazardousOpsDialog = true) }
        } else {
            setIncludeHazardousAppOps(false)
        }
    }

    /**
     * Confirms enabling the hazardous AppOps override after the user acknowledges the warning dialog.
     */
    fun confirmHazardousAppOpsEnabled() {
        local.update { it.copy(showHazardousOpsDialog = false) }
        setIncludeHazardousAppOps(true)
    }

    /**
     * Dismisses the hazardous AppOps warning dialog without enabling hazardous ops.
     */
    fun dismissHazardousOpsDialog() {
        local.update { it.copy(showHazardousOpsDialog = false) }
    }

    /** Updates the category filter chip on the Exclusions screen. */
    fun updateExclusionFilter(mode: ExclusionsFilterMode) {
        local.update { it.copy(exclusionFilter = mode) }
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
     * Records that the user has been told the stored settings were reset. Until then no run can start, because the
     * reset also removed every exclusion.
     */
    fun acknowledgeSettingsReset() {
        settingsRepository.acknowledgeReset()
    }

    /** Acknowledges the message with this id once it has been shown; a newer message stays in place. */
    fun consumeUserMessage(id: Long) {
        local.update { if (it.userMessage?.id == id) it.copy(userMessage = null) else it }
    }

    override fun onCleared() {
        session.detach()
    }

    private fun onRunStateChanged(state: RunState) {
        when (state) {
            is RunState.Finished -> {
                val report = state.report
                local.update { it.copy(latestReport = report, pendingByStage = pendingCounts(report)) }
                showMessage(summarize(report))
            }
            is RunState.Failed -> showMessage(state.message)
            RunState.Idle, is RunState.Running -> Unit
        }
    }

    /** Only an audit says how much is pending; a grant makes the counts of the audit before it meaningless. */
    private fun pendingCounts(report: BatchRunReport): Map<StageId, Int> =
        if (report.dryRun) {
            report.stageResults.associate { stage -> stage.stageId to stage.totalActionable() }
        } else {
            emptyMap()
        }

    private fun summarize(report: BatchRunReport): String {
        val actionable = report.stageResults.sumOf { it.totalActionable() }
        val failed = report.stageResults.sumOf { it.totalFailed() }
        return when {
            report.aborted && report.dryRun -> "Audit aborted: the system stopped answering."
            report.aborted -> "Grant aborted after $actionable changes: the system stopped answering."
            report.cancelled -> "Run cancelled."
            report.dryRun -> "Audit complete: $actionable pending items across ${report.userIds.size} user(s)."
            failed > 0 -> "Grant complete: $actionable updated, $failed failed."
            else -> "Grant complete: $actionable updated with 0 failures."
        }
    }

    private suspend fun buildCatalog(candidates: List<ExclusionAppCandidate>): ExclusionCatalog {
        val labels = try {
            resolveAppLabels(candidates.map { it.packageName })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Labels are a convenience; without them every app is listed under its package name.
            emptyMap()
        }
        return withContext(defaultDispatcher) { ExclusionCatalog.of(candidates, labels) }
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
                showMessage(describe("Could not save settings", error))
            }
        }
    }

    private fun showMessage(text: String) {
        val message = UserMessage(id = ++lastMessageId, text = text)
        local.update { it.copy(userMessage = message) }
    }

    private fun describe(what: String, error: IOException): String =
        error.message?.let { "$what: $it" } ?: "$what."

    /** The part of the UI state that only this ViewModel knows. */
    private data class LocalState(
        val latestReport: BatchRunReport? = null,
        val pendingByStage: Map<StageId, Int> = emptyMap(),
        val showHazardousOpsDialog: Boolean = false,
        val exclusionFilter: ExclusionsFilterMode = ExclusionsFilterMode.ALL,
        val isLoadingApps: Boolean = false,
        val userMessage: UserMessage? = null,
        val settingsResetPending: Boolean = false,
    )

    /** Everything one pass over the catalog depends on. */
    private class ExclusionListRequest(
        val query: String,
        val filter: ExclusionsFilterMode,
        val apps: ExclusionCatalog,
        val excludedPackages: Set<String>,
    )

    private data class ExclusionList(
        val items: List<ExclusionAppItem> = emptyList(),
        val total: Int = 0,
    )
}
