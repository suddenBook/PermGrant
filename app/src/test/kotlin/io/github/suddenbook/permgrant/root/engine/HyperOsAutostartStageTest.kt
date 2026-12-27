package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies that autostart is allowed where it takes effect and where people look at it, as one item per app. */
class HyperOsAutostartStageTest {
    private val fake = FakeDeviceGateways()

    @Test
    fun allowsAutostartTogetherWithTheSwitchOnScreenAsOneItem() {
        val app = app("com.example.messenger")
        install(app)

        val audit = runStage(dryRun = true)
        assertEquals(mapOf("AUTO_START" to 1), audit.breakdownByKey)
        assertEquals(emptyList<String>(), fake.mutatingCalls)

        assertEquals(mapOf("AUTO_START" to 1), runStage(dryRun = false).breakdownByKey)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(AUTO_START_OP, app))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(SWITCH_ON_SCREEN_OP, app))

        val again = runStage(dryRun = false)
        assertEquals(1, again.alreadyCleanCount)
        assertEquals(0, again.actionableCount)
    }

    @Test
    fun correctsASwitchOnScreenThatShowsOffAlthoughAutostartIsAllowed() {
        val app = app("com.example.half")
        install(app)
        fake.pkgOpModes[Triple(AUTO_START_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_ALLOWED

        assertEquals(mapOf("AUTO_START_SWITCH" to 1), runStage(dryRun = false).breakdownByKey)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(SWITCH_ON_SCREEN_OP, app))
    }

    @Test
    fun treatsAPreinstalledAppLikeAnyOtherOnlyWhenHyperOsHoldsItBackToo() {
        val heldBack = app("com.android.browser").copy(isSystemApp = true)
        val trusted = app("com.android.deskclock", uid = 10_301).copy(isSystemApp = true)
        install(heldBack, trusted)
        fake.restrictedSystemApps += heldBack.packageName

        assertEquals(2, runStage(dryRun = false).actionableCount)

        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(AUTO_START_OP, heldBack))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(SWITCH_ON_SCREEN_OP, heldBack))
        // No list shows a switch for the other one, so only what takes effect is worth a write.
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(AUTO_START_OP, trusted))
        assertTrue(fake.setModeCalls.none { it.first == SWITCH_ON_SCREEN_OP && it.second == trusted.packageName })
    }

    @Test
    fun looksAtTheBootBroadcastOnlyOnInternationalBuildsWhichAloneAskForIt() {
        val app = app("com.example.alarm")
        install(app)
        fake.pkgOpModes[Triple(BOOT_COMPLETED_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

        runStage(dryRun = false)
        assertTrue(fake.calls.none { it.startsWith("checkOperationRaw($BOOT_COMPLETED_OP,") })

        fake.isInternational = true
        assertEquals(mapOf("BOOT_COMPLETED" to 1), runStage(dryRun = false).breakdownByKey)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(BOOT_COMPLETED_OP, app))
    }

    @Test
    fun neverAsksForTheSwitchOnScreenWhereTheBuildDoesNotHaveIt() {
        val app = app("com.example.messenger")
        install(app)
        // Before Android 16 the switch shows the op that takes effect, and asking for the other one is an error.
        fake.vendorOps.remove(SWITCH_ON_SCREEN_OP)
        fake.failCalls("checkOperationRaw($SWITCH_ON_SCREEN_OP") { IllegalArgumentException("Bad operation") }

        val metrics = runStage(dryRun = false)

        assertEquals(mapOf("AUTO_START" to 1), metrics.breakdownByKey)
        assertEquals(0, metrics.failedCount)
    }

    @Test
    fun countsAnAppAsFailedAndNamesTheOpWhenOneOfThemStaysClosed() {
        val app = app("com.example.stuck")
        install(app)
        fake.failCalls("setMode($SWITCH_ON_SCREEN_OP") { SecurityException("not today") }

        val metrics = runStage(dryRun = false)

        assertEquals(0, metrics.actionableCount)
        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf("com.example.stuck | AUTO_START_SWITCH -> SecurityException: not today"),
            metrics.errorSamples,
        )
    }

    @Test
    fun leavesCoreUidsAloneAndSaysSoWhenTheBuildDoesNotRevealItsOps() {
        val core = app("com.miui.securitycenter").copy(uid = 1000, isSystemApp = true)
        val app = app("com.example.messenger")
        install(core, app)
        fake.vendorOps.clear()

        val metrics = runStage(dryRun = false)

        assertEquals(2, metrics.expectedSkippedCount)
        assertEquals(mapOf(HyperOsPermissionStage.OPS_UNKNOWN_KEY to 1), metrics.breakdownByKey)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    private fun install(vararg apps: InstalledAppDescriptor) {
        fake.packagesByUser[0] = apps.toMutableList()
        fake.becomeHyperOs(*apps)
    }

    private fun modeOf(opCode: Int, app: InstalledAppDescriptor): Int =
        fake.checkOperationRaw(opCode, app.uid, app.packageName)

    private fun runStage(dryRun: Boolean): StageUserMetrics = HyperOsAutostartStage(fake, fake)
        .execute(fake.stageContext(RunConfiguration(dryRun = dryRun))) { _, _, _ -> }
        .perUserMetrics
        .single()

    private fun app(packageName: String, uid: Int = 10_300) = InstalledAppDescriptor(
        packageName = packageName,
        userId = 0,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = 36,
        hasDedicatedUid = true,
    )

    private companion object {
        const val AUTO_START_OP = 10008
        const val SWITCH_ON_SCREEN_OP = 10053
        const val BOOT_COMPLETED_OP = 10007
    }
}
