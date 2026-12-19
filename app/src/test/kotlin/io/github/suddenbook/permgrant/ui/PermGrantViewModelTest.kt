package io.github.suddenbook.permgrant.ui

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import io.github.suddenbook.permgrant.fakes.FakePreferencesRepository
import io.github.suddenbook.permgrant.fakes.FakeRootSessionRepository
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

/**
 * Verifies PermGrantViewModel state transitions, hazardous-ops confirmation, audit badges,
 * stale-badge invalidation, root guards, exclusions filtering, and onCleared cleanup.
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
        val fakePrefs = FakePreferencesRepository()
        val cleanupScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                    PermGrantViewModel(
                        rootSessionRepository = fakeRoot,
                        preferencesRepository = fakePrefs,
                        resolveAppLabels = { pkgs -> pkgs.associateWith { pkg -> "App:$pkg" } },
                        cleanupScope = cleanupScope,
                    ) as T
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
        val fakePrefs = FakePreferencesRepository()
        val vm = PermGrantViewModel(
            rootSessionRepository = fakeRoot,
            preferencesRepository = fakePrefs,
            resolveAppLabels = { emptyMap() },
            cleanupScope = CoroutineScope(SupervisorJob() + testDispatcher),
        )

        advanceUntilIdle()
        assertTrue(vm.uiState.value.rootState is RootConnectionState.Unavailable)
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertNull(vm.uiState.value.latestReport)
        assertFalse(vm.uiState.value.isRunning)
    }
}
