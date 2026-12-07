package io.github.permgrant.ui

import io.github.permgrant.fakes.FakePreferencesRepository
import io.github.permgrant.fakes.FakeRootSessionRepository
import io.github.permgrant.model.StageId
import io.github.permgrant.ui.state.ExclusionsFilterMode
import io.github.permgrant.ui.state.PermGrantViewModel
import io.github.permgrant.ui.state.RootConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies PermGrantViewModel state transitions, hazardous-ops confirmation, audit badges, and exclusions filtering.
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
    fun connectsRootPopulatesAuditBadgesAndGuardsHazardousOpsToggle() = runTest(testDispatcher) {
        val fakeRoot = FakeRootSessionRepository()
        val fakePrefs = FakePreferencesRepository()
        val vm = PermGrantViewModel(
            rootSessionRepository = fakeRoot,
            preferencesRepository = fakePrefs,
            resolveAppLabels = { pkgs -> pkgs.associateWith { pkg -> "App:$pkg" } },
        )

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

        // Search and filter on Exclusions work reactively
        vm.updateExclusionFilter(ExclusionsFilterMode.THIRD_PARTY)
        assertEquals(listOf("com.example.alpha"), vm.uiState.value.filteredExclusionApps.map { it.packageName })

        vm.togglePackageExclusion("com.example.alpha")
        advanceUntilIdle()
        assertTrue("com.example.alpha" in vm.uiState.value.settings.scope.excludedPackages)
    }
}
