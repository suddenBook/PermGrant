package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.fakes.FakeNetworkAccessGateway
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies that apps cut off in the Security app are reconnected, that a Security app that says nothing is never taken
 * for one that has nothing to say, and that no other app is reached by accident.
 */
class HyperOsNetworkStageTest {
    private val installed = ArrayList<InstalledAppDescriptor>()
    private val securityApp = FakeNetworkAccessGateway(installed)
    private var waitedMs = 0L

    @Test
    fun reconnectsEveryAppThatWasCutOffAndThenFindsNothingLeftToDo() {
        val chat = install("com.example.chat")
        val clone = install("com.example.chat", userId = 999)
        install("com.example.browser")
        securityApp.cutOff(chat, Network.WIFI, Network.MOBILE_DATA_SIM_1, Network.MOBILE_DATA_SIM_2)
        securityApp.cutOff(clone, Network.MOBILE_DATA_SIM_2)

        val audit = runStage(dryRun = true)
        assertEquals(listOf(listOf(3, 1, 0, 0), listOf(1, 0, 0, 0)), audit.map { it.outcomes() })
        assertEquals(
            mapOf("WIFI" to 1, "MOBILE_DATA_SIM_1" to 1, "MOBILE_DATA_SIM_2" to 1),
            audit.first().breakdownByKey,
        )
        assertEquals(emptyList<String>(), securityApp.changes)

        val grant = runStage(dryRun = false)
        assertEquals(audit, grant)
        assertEquals(emptyList<Network>(), securityApp.blocksOf(chat) + securityApp.blocksOf(clone))

        assertEquals(listOf(listOf(0, 2, 0, 0), listOf(0, 1, 0, 0)), runStage(dryRun = true).map { it.outcomes() })
    }

    @Test
    fun countsWhatOneChangeReachesOnTheUidOfASystemAppOnlyOnce() {
        val connected = install("com.miui.settings.one", uid = 10_050, isSystemApp = true)
        val first = install("com.miui.settings.two", uid = 10_050, isSystemApp = true)
        val second = install("com.miui.settings.three", uid = 10_050, isSystemApp = true)
        securityApp.cutOff(first, Network.WIFI)
        securityApp.cutOff(second, Network.WIFI, Network.MOBILE_DATA_SIM_1)

        val audit = runStage(dryRun = true).single()
        val grant = runStage(dryRun = false).single()

        assertEquals(mapOf("WIFI" to 1, "MOBILE_DATA_SIM_1" to 1), audit.breakdownByKey)
        assertEquals(listOf(2, 1, 0, 0), audit.outcomes())
        assertEquals(audit, grant)
        assertEquals(
            listOf("0/com.miui.settings.two WIFI", "0/com.miui.settings.three MOBILE_DATA_SIM_1"),
            securityApp.changes,
        )
        assertTrue(listOf(connected, first, second).all { securityApp.blocksOf(it).isEmpty() })
    }

    @Test
    fun leavesASystemAppAloneWhoseChangeWouldReachAnExcludedPackageOfAnyUser() {
        val system = install("com.miui.gallery", uid = 10_050, isSystemApp = true)
        install("com.miui.gallery", uid = 99_910_050, userId = 999, isSystemApp = true)
        val onCoreUid = install("com.example.vendor.tool", uid = 1_000)
        install("com.example.chat", uid = 10_051)
        for (app in installed) securityApp.cutOff(app, Network.WIFI)

        // Each shares its app id with an excluded package. The dual app and the third-party app change by themselves.
        val (mainUser, dualApps) = runStage(dryRun = false, partlyScopedUids = setOf(1_010_050, 1_000, 1_010_051))

        assertEquals(
            mapOf(BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY to 2, "WIFI" to 1),
            mainUser.breakdownByKey,
        )
        assertEquals(mapOf("WIFI" to 1), dualApps.breakdownByKey)
        assertEquals(listOf(system, onCoreUid), installed.filter { securityApp.blocksOf(it).isNotEmpty() })
    }

    @Test
    fun waitsForASecurityAppThatIsStillStartingOrRestartsInBetween() {
        install("com.example.chat")
        val unlucky = install("com.example.mail")
        for (app in installed) securityApp.cutOff(app, Network.WIFI)
        securityApp.questionsUntilStarted = 3
        securityApp.onQuestion = { app ->
            if (app == unlucky && waitedMs == 600L) securityApp.questionsUntilStarted = 2
        }

        val metrics = runStage(dryRun = false).single()

        assertEquals(listOf(2, 0, 0, 0), metrics.outcomes())
        assertEquals(1_000L, waitedMs)
    }

    @Test
    fun givesUpOnASilentSecurityAppOncePerRunAndWithOneFailure() {
        for (userId in listOf(0, 999)) {
            for (index in 1..3) install("com.example.app$index", userId = userId)
        }
        securityApp.questionsUntilStarted = Int.MAX_VALUE

        val (mainUser, dualApps) = runStage(dryRun = false)

        assertEquals(listOf(0, 0, 2, 1), mainUser.outcomes())
        assertEquals(listOf("network rules -> no answer from the Security app within 20 s"), mainUser.errorSamples)
        assertEquals(listOf(0, 0, 3, 0), dualApps.outcomes())
        assertEquals(mapOf(HyperOsNetworkStage.NO_ANSWER_KEY to 3), dualApps.breakdownByKey)
        assertEquals(HyperOsNetworkStage.PATIENCE_MS, waitedMs)
        assertEquals(emptyList<String>(), securityApp.changes)
    }

    @Test
    fun countsNoChangeThatItCouldNotReadBackAndMakesNoFurtherOne() {
        val app = install("com.example.chat")
        install("com.example.browser")
        securityApp.cutOff(app, Network.WIFI, Network.MOBILE_DATA_SIM_1)
        securityApp.onQuestion = {
            if (securityApp.changes.isNotEmpty()) securityApp.questionsUntilStarted = Int.MAX_VALUE
        }

        val metrics = runStage(dryRun = false).single()

        assertEquals(listOf(0, 0, 2, 1), metrics.outcomes())
        assertEquals(listOf("0/com.example.chat WIFI"), securityApp.changes)
    }

    @Test
    fun goesOnAfterAFailedQuestionUnlessTheSecurityAppIsGoneAltogether() {
        for (index in 1..6) securityApp.cutOff(install("com.example.app$index"), Network.WIFI)
        securityApp.onQuestion = { app -> check(app.packageName != "com.example.app2") { "simulated failure" } }

        val metrics = runStage(dryRun = true).single()
        assertEquals(listOf(5, 0, 0, 1), metrics.outcomes())
        assertEquals(
            listOf("com.example.app2 | WIFI -> IllegalStateException: simulated failure"),
            metrics.errorSamples,
        )

        securityApp.onQuestion = { app -> if (app.packageName == "com.example.app2") securityApp.isGone = true }
        // One failure for the app in question, one for the Security app as a whole, and that is the end of it.
        assertEquals(listOf(1, 0, 3, 2), runStage(dryRun = true).single().outcomes())
    }

    @Test
    fun stopsWaitingOnceTheRunIsCancelled() {
        for (index in 1..3) install("com.example.app$index")
        securityApp.questionsUntilStarted = Int.MAX_VALUE

        val metrics = runStage(dryRun = false, cancellation = RunCancellation { waitedMs >= 1_000L }).single()

        assertEquals(1_000L, waitedMs)
        assertEquals(1, metrics.packagesEvaluated)
        assertEquals(listOf(0, 0, 1, 0), metrics.outcomes())
    }

    @Test
    fun asksASecondTimeBeforeItBlamesAnotherAppForARefusal() {
        val unlucky = install("com.example.unlucky")
        val held = install("com.example.held")
        val system = install("com.miui.gallery", uid = 10_050, isSystemApp = true)
        val heldOnTheSameUid = install("com.miui.gallery.widget", uid = 10_050, isSystemApp = true)
        for (app in installed) securityApp.cutOff(app, Network.WIFI)
        securityApp.heldByAnotherApp += setOf(held.packageName, heldOnTheSameUid.packageName)
        securityApp.onChange = { if (securityApp.changes.size == 1) securityApp.questionsUntilStarted = 2 }

        val metrics = runStage(dryRun = false).single()

        // The first change got lost in a restart. The one of the system app was refused for its neighbour's sake alone.
        assertEquals(mapOf("WIFI" to 2, HyperOsNetworkStage.HELD_BY_ANOTHER_APP_KEY to 2), metrics.breakdownByKey)
        assertEquals(listOf(2, 0, 2, 0), metrics.outcomes())
        assertTrue(listOf(unlucky, system).all { securityApp.blocksOf(it).isEmpty() })
    }

    @Test
    fun countsAnAppThatIsCutOffAgainAtOnceAsAFailure() {
        val app = install("com.example.chat")
        securityApp.cutOff(app, Network.WIFI)
        securityApp.cutOffAgain.add(app.packageName)

        val metrics = runStage(dryRun = false).single()

        assertEquals(listOf(0, 0, 0, 1), metrics.outcomes())
        assertEquals(
            listOf("com.example.chat | WIFI -> cut off again right after the change"),
            metrics.errorSamples,
        )
    }

    @Test
    fun asksOnlyAboutAppsWithNetworkAccessAndRulesOfTheirOwn() {
        install("com.example.offline", permissions = emptyList())
        val plugin = install("com.example.chat.plugin", permissions = emptyList(), hasDedicatedUid = false)
        install("com.example.chat", userId = 10)
        install("com.example.offline", userId = 10, permissions = emptyList())
        securityApp.cutOff(plugin, Network.WIFI)

        val (mainUser, otherUser) = runStage(dryRun = false)

        // A package without the permission gets it from the one it shares its uid with, and can be cut off on its own.
        assertEquals(mapOf("WIFI" to 1), mainUser.breakdownByKey)
        assertEquals(listOf(1, 0, 1, 0), mainUser.outcomes())
        assertEquals(mapOf(HyperOsBatteryStage.MAIN_USER_DECIDES_KEY to 1), otherUser.breakdownByKey)
        assertEquals(listOf(0, 0, 2, 0), otherUser.outcomes())
    }

    @Test
    fun hasNothingToDoOnADeviceWithoutTheSecurityApp() {
        for (index in 1..2) install("com.example.app$index")
        securityApp.networks = emptyList()

        val metrics = runStage(dryRun = false).single()

        assertEquals(mapOf(HyperOsNetworkStage.NO_SECURITY_APP_KEY to 2), metrics.breakdownByKey)
        assertEquals(listOf(0, 0, 2, 0), metrics.outcomes())
    }

    private fun install(
        packageName: String,
        uid: Int? = null,
        userId: Int = 0,
        isSystemApp: Boolean = false,
        permissions: List<String> = listOf("android.permission.INTERNET"),
        hasDedicatedUid: Boolean = true,
    ): InstalledAppDescriptor {
        val app = InstalledAppDescriptor(
            packageName = packageName,
            userId = userId,
            uid = uid ?: (userId * 100_000 + 10_300 + installed.size),
            isSystemApp = isSystemApp,
            targetSdkVersion = 36,
            requestedPermissions = permissions,
            hasDedicatedUid = hasDedicatedUid,
        )
        installed.add(app)
        return app
    }

    private fun runStage(
        dryRun: Boolean,
        partlyScopedUids: Set<Int> = emptySet(),
        cancellation: RunCancellation = RunCancellation(),
    ): List<StageUserMetrics> {
        val context = FakeDeviceGateways().stageContext(
            config = RunConfiguration(dryRun = dryRun),
            packagesByUser = installed.groupBy { it.userId },
            partlyScopedUids = partlyScopedUids,
            cancellation = cancellation,
        )
        return HyperOsNetworkStage(securityApp, pause = { waitedMs += it })
            .execute(context) { _, _, _ -> }
            .perUserMetrics
    }

    /** How many items were changed, were clean already, were skipped and failed. */
    private fun StageUserMetrics.outcomes(): List<Int> =
        listOf(actionableCount, alreadyCleanCount, expectedSkippedCount, failedCount)
}
