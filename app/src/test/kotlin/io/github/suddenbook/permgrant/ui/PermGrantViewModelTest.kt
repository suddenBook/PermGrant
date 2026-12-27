package io.github.suddenbook.permgrant.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import io.github.suddenbook.permgrant.data.RootConnectionState
import io.github.suddenbook.permgrant.fakes.FakeRootSession
import io.github.suddenbook.permgrant.fakes.FakeSettingsRepository
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.ui.state.ExclusionsFilterMode
import io.github.suddenbook.permgrant.ui.state.PermGrantUiState
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * Verifies how PermGrantViewModel derives its state from the settings store and the root session, and that
 * settings changes, run control and one-off messages hold up when events arrive close together.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PermGrantViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val session = FakeRootSession()
    private val settings = FakeSettingsRepository()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun hazardousAppOpsAreEnabledOnlyAfterConfirmation() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.rootState is RootConnectionState.Connected)

        vm.requestHazardousAppOpsToggle(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showHazardousOpsDialog)
        assertFalse(vm.uiState.value.settings.stages.includeHazardousAppOps)

        vm.dismissHazardousOpsDialog()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showHazardousOpsDialog)
        assertFalse(settings.storedSettings.stages.includeHazardousAppOps)

        vm.requestHazardousAppOpsToggle(true)
        vm.confirmHazardousAppOpsEnabled()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showHazardousOpsDialog)
        assertTrue(vm.uiState.value.settings.stages.includeHazardousAppOps)

        vm.requestHazardousAppOpsToggle(false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showHazardousOpsDialog)
        assertFalse(vm.uiState.value.settings.stages.includeHazardousAppOps)
    }

    @Test
    fun auditFillsTheBadgesAndAnyLaterSettingsChangeClearsThem() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isRunning)
        assertTrue(vm.uiState.value.activeRunDryRun)
        assertFalse(vm.uiState.value.canExecute)

        session.finishRun()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isRunning)
        assertNotNull(vm.uiState.value.latestReport)
        assertEquals(5, vm.uiState.value.pendingByStage[StageId.RUNTIME_PERMISSIONS])
        assertEquals("Audit complete: 5 pending items across 1 user(s).", vm.uiState.value.userMessage?.text)

        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.pendingByStage.isEmpty())
        assertNotNull(vm.uiState.value.latestReport)
    }

    @Test
    fun filterChipNarrowsTheListOfInstalledApps() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.totalInstalledAppsCount)

        vm.updateExclusionFilter(ExclusionsFilterMode.THIRD_PARTY)
        advanceUntilIdle()
        assertEquals(ExclusionsFilterMode.THIRD_PARTY, vm.uiState.value.exclusionFilter)
        assertEquals(listOf("com.example.alpha"), vm.uiState.value.filteredExclusionApps.map { it.packageName })

        vm.togglePackageExclusion("com.example.alpha")
        advanceUntilIdle()
        assertTrue("com.example.alpha" in vm.uiState.value.settings.scope.excludedPackages)
        assertTrue(vm.uiState.value.filteredExclusionApps.single().isExcluded)

        vm.clearAllExclusions()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.settings.scope.excludedPackages.isEmpty())
        assertFalse(vm.uiState.value.filteredExclusionApps.single().isExcluded)
    }

    @Test
    fun attachesAndConnectsOnCreationAndOnlyDetachesWhenCleared() = runTest(testDispatcher) {
        val store = ViewModelStore()
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = newViewModel() as T
            },
        )[PermGrantViewModel::class.java]
        advanceUntilIdle()
        assertEquals(listOf("attach", "connect", "loadExclusionCandidates"), session.calls)

        store.clear()
        advanceUntilIdle()
        assertEquals(listOf("attach", "connect", "loadExclusionCandidates", "detach"), session.calls)
    }

    @Test
    fun ignoresBatchRunRequestsWhenRootIsUnavailable() = runTest(testDispatcher) {
        session.connectOutcome = RootConnectionState.Unavailable("Root unavailable")
        val vm = newViewModel()

        advanceUntilIdle()
        assertTrue(vm.uiState.value.rootState is RootConnectionState.Unavailable)
        assertFalse(vm.uiState.value.canExecute)
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertTrue(session.startedRuns.isEmpty())
        assertFalse(vm.uiState.value.isRunning)
    }

    @Test
    fun retryConnectsAgainAndLoadsTheAppsOnceRootIsThere() = runTest(testDispatcher) {
        session.connectOutcome = RootConnectionState.Unavailable("Root unavailable")
        val vm = newViewModel()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.totalInstalledAppsCount)

        session.connectOutcome = RootConnectionState.Connected(FakeRootSession.sampleEnvironment())
        vm.refreshRootEnvironment()
        advanceUntilIdle()

        assertEquals(2, session.calls.count { it == "connect" })
        assertEquals(2, vm.uiState.value.totalInstalledAppsCount)
        assertFalse(vm.uiState.value.isLoadingApps)
    }

    @Test
    fun twoStageTogglesIssuedBackToBackBothSurvive() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        // The screen keeps showing the old settings while both changes are on their way to the store.
        settings.holdEmissions()
        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        vm.setStageEnabled(StageId.NOTIFICATIONS, false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.settings.stages.batteryWhitelist)

        settings.releaseEmissions()
        advanceUntilIdle()

        assertTrue(settings.storedSettings.stages.batteryWhitelist)
        assertFalse(settings.storedSettings.stages.notifications)
        assertEquals(settings.storedSettings, vm.uiState.value.settings)
    }

    @Test
    fun scopeToggleRacingAnExclusionChangeKeepsTheExclusion() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        settings.holdEmissions()
        vm.togglePackageExclusion("com.example.bank")
        vm.updateScope { it.copy(includeSystem = !it.includeSystem) }
        vm.setIncludeUndeclaredAppOps(false)
        settings.releaseEmissions()
        advanceUntilIdle()

        val shown = vm.uiState.value.settings
        assertEquals(setOf("com.example.bank"), shown.scope.excludedPackages)
        assertFalse(shown.scope.includeSystem)
        assertFalse(shown.stages.includeUndeclaredAppOps)
    }

    @Test
    fun runCannotStartBeforeSettingsHaveLoaded() = runTest(testDispatcher) {
        settings.holdEmissions()
        val vm = newViewModel()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.rootState is RootConnectionState.Connected)
        assertFalse(vm.uiState.value.settingsLoaded)
        assertFalse(vm.uiState.value.canExecute)
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()
        assertTrue(session.startedRuns.isEmpty())

        settings.releaseEmissions()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canExecute)
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        assertTrue(session.startedRuns.single().dryRun)
    }

    @Test
    fun runUsesTheStoredSettingsEvenWhenTheScreenHasNotCaughtUp() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        settings.holdEmissions()
        vm.togglePackageExclusion("com.example.bank")
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.settings.scope.excludedPackages.isEmpty())
        assertEquals(setOf("com.example.bank"), session.startedRuns.single().scope.excludedPackages)
    }

    @Test
    fun runIsNotStartedWhenAPendingChangeLeavesNothingToDo() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        settings.holdEmissions()
        vm.updateScope { it.copy(includeThirdParty = false, includeSystem = false) }
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()

        assertTrue(session.startedRuns.isEmpty())
    }

    @Test
    fun runIsNotStartedWhenAPendingChangeLeavesOnlyStagesTheDeviceDoesNotHave() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        settings.holdEmissions()
        StageId.availableOn(isHyperOs = false).forEach { stageId -> vm.setStageEnabled(stageId, false) }
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()

        assertTrue("the stages of HyperOS are on", settings.storedSettings.stages.hyperOsPermissions)
        assertTrue(session.startedRuns.isEmpty())
    }

    @Test
    fun unreadableSettingsStopARunBeforeItStarts() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        settings.updateFailure = IOException("disk error")
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()

        assertTrue(session.startedRuns.isEmpty())
        assertEquals(
            "Could not read settings, so nothing was started: disk error",
            vm.uiState.value.userMessage?.text,
        )
    }

    @Test
    fun failedSettingsWriteIsReportedInsteadOfCrashing() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        settings.updateFailure = IOException("disk full")
        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.settings.stages.batteryWhitelist)
        assertEquals("Could not save settings: disk full", vm.uiState.value.userMessage?.text)
    }

    @Test
    fun cancelIssuedRightAfterStartReachesTheSessionForThatRun() = runTest(testDispatcher) {
        // Runs in place like the real main thread, so the start has reached the session when cancel follows.
        val vm = newViewModel(UnconfinedTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.startBatchRun(dryRun = false)
        vm.cancelActiveRun()

        assertEquals(1, session.startedRuns.size)
        assertEquals(listOf(1), session.cancelledRunIds)
    }

    @Test
    fun cancelIssuedBeforeTheStartReachedTheSessionKeepsTheRunFromStarting() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        vm.startBatchRun(dryRun = false)
        vm.cancelActiveRun()
        advanceUntilIdle()

        assertTrue("cancelRun" in session.calls)
        assertTrue(session.startedRuns.isEmpty())
        assertFalse(vm.uiState.value.isRunning)
    }

    @Test
    fun lastReportSurvivesTheStartOfANewRun() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        session.finishRun()
        advanceUntilIdle()
        val auditReport = vm.uiState.value.latestReport

        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isRunning)
        assertFalse(vm.uiState.value.activeRunDryRun)
        assertNotNull(auditReport)
        assertEquals(auditReport, vm.uiState.value.latestReport)
        assertEquals(5, vm.uiState.value.pendingByStage[StageId.RUNTIME_PERMISSIONS])

        val grantReport = FakeRootSession.sampleReport(dryRun = false, actionable = 4)
        session.finishRun(grantReport)
        advanceUntilIdle()
        assertEquals(grantReport, vm.uiState.value.latestReport)
        assertTrue(vm.uiState.value.pendingByStage.isEmpty())
        assertEquals("Grant complete: 4 updated with 0 failures.", vm.uiState.value.userMessage?.text)
    }

    @Test
    fun anAbortedGrantIsNotAnnouncedAsComplete() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()

        session.finishRun(FakeRootSession.sampleReport(dryRun = false, actionable = 3).copy(aborted = true))
        advanceUntilIdle()

        assertEquals(
            "Grant aborted after 3 changes: the system stopped answering.",
            vm.uiState.value.userMessage?.text,
        )
    }

    @Test
    fun failedRunShowsItsMessageAndKeepsTheEarlierReport() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        session.finishRun()
        advanceUntilIdle()
        val auditReport = vm.uiState.value.latestReport

        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()
        assertNull(vm.uiState.value.userMessage)
        session.failRun("The root process stopped before it had answered.", rootLost = true)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isRunning)
        assertEquals("The root process stopped before it had answered.", vm.uiState.value.userMessage?.text)
        assertEquals(auditReport, vm.uiState.value.latestReport)
    }

    @Test
    fun outcomeThatArrivedWhileNoScreenWasThereIsShownOnStart() = runTest(testDispatcher) {
        session.startRun(RunConfiguration(dryRun = true))
        session.finishRun()

        val vm = newViewModel()
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.latestReport)
        assertEquals("Audit complete: 5 pending items across 1 user(s).", vm.uiState.value.userMessage?.text)
    }

    @Test
    fun userMessageIsConsumedByIdSoANewerOneIsKept() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        session.finishRun()
        advanceUntilIdle()
        val older = vm.uiState.value.userMessage!!

        settings.updateFailure = IOException("disk full")
        vm.setStageEnabled(StageId.BATTERY_WHITELIST, true)
        advanceUntilIdle()
        val newer = vm.uiState.value.userMessage!!
        assertNotEquals(older.id, newer.id)

        vm.consumeUserMessage(older.id)
        advanceUntilIdle()
        assertEquals(newer, vm.uiState.value.userMessage)

        vm.consumeUserMessage(newer.id)
        advanceUntilIdle()
        assertNull(vm.uiState.value.userMessage)
    }

    @Test
    fun progressIsExposedOnItsOwnAndDoesNotReEmitTheUiState() = runTest(testDispatcher) {
        val vm = newViewModel()
        val emitted = mutableListOf<PermGrantUiState>()
        backgroundScope.launch { vm.uiState.collect { emitted += it } }
        advanceUntilIdle()
        vm.startBatchRun(dryRun = true)
        advanceUntilIdle()
        val emittedBeforeProgress = emitted.size

        session.reportProgress(FakeRootSession.sampleProgress(processed = 1))
        advanceUntilIdle()
        session.reportProgress(FakeRootSession.sampleProgress(processed = 2))
        advanceUntilIdle()

        assertEquals(FakeRootSession.sampleProgress(processed = 2), vm.runProgress.value)
        assertEquals(emittedBeforeProgress, emitted.size)
    }

    @Test
    fun searchTextNarrowsTheListAndExcludedAppsMoveToTheFront() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()
        assertEquals(
            listOf("com.android.systemtool", "com.example.alpha"),
            vm.uiState.value.filteredExclusionApps.map { it.packageName },
        )

        vm.togglePackageExclusion("com.example.alpha")
        advanceUntilIdle()
        assertEquals(
            listOf("com.example.alpha", "com.android.systemtool"),
            vm.uiState.value.filteredExclusionApps.map { it.packageName },
        )

        vm.exclusionQuery.setTextAndPlaceCursorAtEnd(" SystemTool")
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals(listOf("com.android.systemtool"), vm.uiState.value.filteredExclusionApps.map { it.packageName })
        assertEquals(2, vm.uiState.value.totalInstalledAppsCount)
    }

    @Test
    fun failedAppListLoadIsReportedAndCanBeRetried() = runTest(testDispatcher) {
        session.candidatesResult = Result.failure(IllegalStateException("The root service is not connected."))
        val vm = newViewModel()
        advanceUntilIdle()
        assertEquals("The root service is not connected.", vm.uiState.value.userMessage?.text)
        assertFalse(vm.uiState.value.isLoadingApps)

        session.candidatesResult = Result.success(emptyList())
        vm.loadExclusionCandidates()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.totalInstalledAppsCount)
        assertEquals(2, session.calls.count { it == "loadExclusionCandidates" })
    }

    @Test
    fun aResetOfTheStoredSettingsBlocksRunsUntilItIsAcknowledged() = runTest(testDispatcher) {
        settings.wasReset.value = true
        val vm = newViewModel()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.settingsResetPending)
        assertFalse(vm.uiState.value.canExecute)
        vm.startBatchRun(dryRun = false)
        advanceUntilIdle()
        assertTrue(session.startedRuns.isEmpty())

        vm.acknowledgeSettingsReset()
        advanceUntilIdle()

        assertFalse(settings.wasReset.value)
        assertFalse(vm.uiState.value.settingsResetPending)
        assertTrue(vm.uiState.value.canExecute)
    }

    @Test
    fun settingsThatWereReadNormallyBlockNothing() = runTest(testDispatcher) {
        val vm = newViewModel()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.settingsResetPending)
        assertTrue(vm.uiState.value.canExecute)
    }

    private fun newViewModel(dispatcher: CoroutineDispatcher = testDispatcher): PermGrantViewModel {
        Dispatchers.setMain(dispatcher)
        return PermGrantViewModel(
            session = session,
            settingsRepository = settings,
            resolveAppLabels = { packages -> packages.associateWith { "App:$it" } },
            defaultDispatcher = dispatcher,
        )
    }
}
