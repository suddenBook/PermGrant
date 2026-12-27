package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies which apps are exempted from HyperOS's battery saver and what the report says about all the others. */
class HyperOsBatteryStageTest {
    private val strategies = LinkedHashMap<String, String>()
    private val fake = FakeDeviceGateways().apply {
        batteryStrategies = strategies
        packagesByUser[0] = ArrayList()
    }
    private var nextAppId = 10_300

    @Test
    fun exemptsEveryAppWhoseStrategyLastsAndShowsWhichLimitsWereSetByHand() {
        install("com.example.chat", "miuiAuto")
        install("com.example.limited", "restrictBg")
        install("com.example.silenced", "noBg")
        install("com.example.free", "noRestrict")
        install("com.example.plugin", "miuiAuto", isLaunchable = false)
        install("com.example.unlisted", strategy = null)
        install("com.miui.gallery", "miuiAuto", isSystemApp = true)

        for (dryRun in listOf(true, false)) {
            assertEquals("nothing changes before the grant", "miuiAuto", strategies["com.example.chat"])
            val metrics = runStage(dryRun).single()

            assertEquals(
                mapOf(
                    HyperOsBatteryStage.UNRESTRICTED_KEY to 1,
                    // The report prints the key, and an audit lifts nothing.
                    "HAND_SET_LIMIT" to 2,
                    HyperOsBatteryStage.NO_LAUNCHER_ENTRY_KEY to 1,
                    HyperOsBatteryStage.NOT_MANAGED_KEY to 1,
                ),
                metrics.breakdownByKey,
            )
            assertEquals(listOf(3, 1, 3, 0), metrics.outcomes())
        }
        assertEquals(
            setOf("com.example.chat", "com.example.limited", "com.example.silenced", "com.example.free"),
            strategies.filterValues { it == "noRestrict" }.keys,
        )
    }

    @Test
    fun countsAStrategyThatDidNotChangeAsAFailure() {
        install("com.example.stuck", "restrictBg")
        fake.batteryStrategyChangeIgnored.add("com.example.stuck")

        val metrics = runStage(dryRun = false).single()

        assertEquals(listOf(0, 0, 0, 1), metrics.outcomes())
        assertEquals(
            listOf("com.example.stuck -> battery strategy is restrictBg after the change"),
            metrics.errorSamples,
        )
    }

    @Test
    fun saysThatTheMainUserDecidesOnlyAboutAppsTheMainUserHas() {
        install("com.example.chat", "noRestrict")
        for (userId in listOf(10, 999)) {
            install("com.example.chat", strategy = null, userId = userId)
            install("com.example.elsewhere", strategy = null, userId = userId)
            install("com.miui.gallery", strategy = null, userId = userId, isSystemApp = true)
        }

        for (metrics in runStage(dryRun = false).drop(1)) {
            assertEquals(
                mapOf(HyperOsBatteryStage.MAIN_USER_DECIDES_KEY to 1, HyperOsBatteryStage.NOT_MANAGED_KEY to 1),
                metrics.breakdownByKey,
            )
            assertEquals(listOf(0, 0, 3, 0), metrics.outcomes())
        }
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun leavesAnAppAloneWhoseAppIdAnotherUsersExcludedPackageShares() {
        val app = install("com.example.shared", "miuiAuto")

        val metrics = runStage(dryRun = false, partlyScopedUids = setOf(1_000_000 + app.uid)).single()

        assertEquals(mapOf(BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY to 1), metrics.breakdownByKey)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun stopsBeforeTheNamesOfExemptAppsOutgrowTheSettingHyperOsKeepsThemIn() {
        // Each name takes 100 characters of the list, and one app that is exempt already has its share of it.
        fun nameOf(index: Int) = "com.example.app$index.".padEnd(98, 'x')
        install(nameOf(0), "noRestrict", isSystemApp = true)
        for (index in 1..HyperOsBatteryStage.MAX_LIST_LENGTH / 100) install(nameOf(index), "miuiAuto")

        for (dryRun in listOf(true, false)) {
            assertEquals(
                mapOf(HyperOsBatteryStage.UNRESTRICTED_KEY to 99, HyperOsBatteryStage.LIST_FULL_KEY to 1),
                runStage(dryRun).single().breakdownByKey,
            )
        }
        assertEquals(100, strategies.values.count { it == "noRestrict" })
    }

    @Test
    fun changesNothingWhenTheStrategiesCannotBeRead() {
        install("com.example.chat", "miuiAuto")
        fake.failCalls("readStrategies")

        val metrics = runStage(dryRun = false).single()

        assertEquals(listOf(0, 0, 0, 1), metrics.outcomes())
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    private fun install(
        packageName: String,
        strategy: String?,
        userId: Int = 0,
        isSystemApp: Boolean = false,
        isLaunchable: Boolean = true,
    ): InstalledAppDescriptor {
        val app = InstalledAppDescriptor(
            packageName = packageName,
            userId = userId,
            uid = userId * 100_000 + nextAppId++,
            isSystemApp = isSystemApp,
            targetSdkVersion = 36,
        )
        fake.packagesByUser.getOrPut(userId) { ArrayList() }.add(app)
        if (strategy != null) strategies[packageName] = strategy
        if (isLaunchable) fake.launchablePackages.add(packageName)
        return app
    }

    private fun runStage(dryRun: Boolean, partlyScopedUids: Set<Int> = emptySet()): List<StageUserMetrics> {
        val context = fake.stageContext(RunConfiguration(dryRun = dryRun), partlyScopedUids = partlyScopedUids)
        return HyperOsBatteryStage(fake, fake).execute(context) { _, _, _ -> }.perUserMetrics
    }

    /** How many packages were changed, were clean already, were skipped and failed. */
    private fun StageUserMetrics.outcomes(): List<Int> =
        listOf(actionableCount, alreadyCleanCount, expectedSkippedCount, failedCount)
}
