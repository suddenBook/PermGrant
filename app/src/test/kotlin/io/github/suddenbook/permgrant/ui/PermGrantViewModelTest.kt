package io.github.suddenbook.permgrant.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import io.github.suddenbook.permgrant.fakes.FakeRootSessionRepository
import io.github.suddenbook.permgrant.fakes.FakeSettingsRepository
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.ui.state.ExclusionsFilterMode
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModel
import io.github.suddenbook.permgrant.ui.state.RootConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * Verifies PermGrantViewModel state transitions, hazardous-ops confirmation, audit badges,
 * stale-badge invalidation, root guards, exclusions filtering, settings updates, and onCleared cleanup.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PermGrantViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun connectsRootPopulatesAuditBadgesGuardsHazardousOpsAndClearsStaleBadgesOnConfigChange() = runTest(testDispatcher) {
        val fakeRoot = FakeRootSessionRepository()
        val fakeSettings = FakeSettingsRepository()
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    newViewModel(fakeRoot, fakeSettings) as T
            },
        )[PermGrantViewModel::class.java]

        advanceUntilIdle()
        assertTrue(vm.uiState.value.rootState is RootConnectionState.Connected)
        assertEquals(2, vm.uiState.value.totalInstalledAppsCount)

        // Enabling hazardous ops must open the warning dialog instead of flipping immediately
        vm.requestHazardousAppOpsToggle(true)
        assertTrue(vm.uiState.value.showHazardousOpsDialog)
        assertFalse(vm.uiState.value.settings.stages.includeHazardousAppOps)

        vm.confirmHazardousAppOpsEnabled()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showHazardousOpsDialog)
        assertTrue(vm.uiState.value.settings.stages.includeHazardousAppOps)

        // Running Audit populates pendingByStage badges and latestReport
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.latestReport)
        assertEquals(5, vm.uiState.value.pendingByStage[StageId.RUNTIME_PERMISSIONS])

        // Changing scope/stage settings clears stale audit badges
        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.pendingByStage.isEmpty())

        // Search and filter on Exclusions work reactively
        vm.updateExclusionFilter(ExclusionsFilterMode.THIRD_PARTY)
        assertEquals(listOf("com.example.alpha"), vm.uiState.value.filteredExclusionApps.map { it.packageName })

        vm.togglePackageExclusion("com.example.alpha")
        advanceUntilIdle()
        assertTrue("com.example.alpha" in vm.uiState.value.settings.scope.excludedPackages)

        // Clearing ViewModelStore MUST actually disconnect RootService (regression for cancelled viewModelScope)
        store.clear()
        advanceUntilIdle()
        assertEquals(1, fakeRoot.disconnectCallCount)
    }

    @Test
    fun ignoresBatchRunRequestsWhenRootIsUnavailable() = runTest(testDispatcher) {
        val fakeRoot = FakeRootSessionRepository().apply {
            environmentResult = Result.failure(IllegalStateException("Root unavailable"))
        }
        val vm = newViewModel(fakeRoot, FakeSettingsRepository())

        advanceUntilIdle()
        assertTrue(vm.uiState.value.rootState is RootConnectionState.Unavailable)
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.latestReport)
        assertFalse(vm.uiState.value.isRunning)
    }

    @Test
    fun twoStageTogglesIssuedBackToBackBothSurvive() = runTest(testDispatcher) {
        val fakeSettings = FakeSettingsRepository()
        val vm = newViewModel(FakeRootSessionRepository(), fakeSettings)
        advanceUntilIdle()

        // The screen keeps showing the old settings while both changes are on their way to the store.
        fakeSettings.holdEmissions()
        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        vm.setStageEnabled(StageId.NOTIFICATIONS, false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.settings.stages.batteryWhitelist)

        fakeSettings.releaseEmissions()
        advanceUntilIdle()

        assertTrue(fakeSettings.storedSettings.stages.batteryWhitelist)
        assertFalse(fakeSettings.storedSettings.stages.notifications)
        assertEquals(fakeSettings.storedSettings, vm.uiState.value.settings)
    }

    @Test
    fun scopeToggleRacingAnExclusionChangeKeepsTheExclusion() = runTest(testDispatcher) {
        val fakeSettings = FakeSettingsRepository()
        val vm = newViewModel(FakeRootSessionRepository(), fakeSettings)
        advanceUntilIdle()

        fakeSettings.holdEmissions()
        vm.togglePackageExclusion("com.example.bank")
        vm.updateScope { it.copy(includeSystem = !it.includeSystem) }
        vm.setIncludeUndeclaredAppOps(false)
        fakeSettings.releaseEmissions()
        advanceUntilIdle()

        val settings = vm.uiState.value.settings
        assertEquals(setOf("com.example.bank"), settings.scope.excludedPackages)
        assertFalse(settings.scope.includeSystem)
        assertFalse(settings.stages.includeUndeclaredAppOps)
    }

    @Test
    fun runCannotStartBeforeSettingsHaveLoaded() = runTest(testDispatcher) {
        val fakeRoot = FakeRootSessionRepository()
        val fakeSettings = FakeSettingsRepository().apply { holdEmissions() }
        val vm = newViewModel(fakeRoot, fakeSettings)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.rootState is RootConnectionState.Connected)
        assertFalse(vm.uiState.value.settingsLoaded)
        assertFalse(vm.uiState.value.canExecute)
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()
        assertNull(fakeRoot.lastRunConfig)

        fakeSettings.releaseEmissions()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canExecute)
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertNotNull(fakeRoot.lastRunConfig)
    }

    @Test
    fun failedSettingsWriteIsReportedInsteadOfCrashing() = runTest(testDispatcher) {
        val fakeSettings = FakeSettingsRepository()
        val vm = newViewModel(FakeRootSessionRepository(), fakeSettings)
        advanceUntilIdle()

        fakeSettings.updateFailure = IOException("disk full")
        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.settings.stages.batteryWhitelist)
        assertEquals("Could not save settings: disk full", vm.uiState.value.statusBannerMessage)
    }

    private fun newViewModel(
        rootSessionRepository: FakeRootSessionRepository,
        settingsRepository: FakeSettingsRepository,
    ) = PermGrantViewModel(
        rootSessionRepository = rootSessionRepository,
        settingsRepository = settingsRepository,
        resolveAppLabels = { packages -> packages.associateWith { "App:$it" } },
        cleanupScope = CoroutineScope(SupervisorJob() + testDispatcher),
    )
}
