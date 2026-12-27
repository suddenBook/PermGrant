package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stages 5, 6, 7, and 8: Background Data, Auto-Revoke/Hibernation, Restricted Settings/ECM,
 * and Battery / Doze Whitelist, including that each change is counted from a read taken after it.
 */
class SystemExemptionStagesTest {
    @Test
    fun backgroundDataStageClearsRejectAddsAllowAndSkipsCoreUids() {
        val fake = FakeDeviceGateways()
        val app = app("com.example.sync", 10400)
        val core = InstalledAppDescriptor("android", 0, 1000, isSystemApp = true, targetSdkVersion = 37)
        fake.packagesByUser[0] = mutableListOf(app, core)
        fake.uidNetPolicies[10400] = PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND
        fake.pkgOpModes[Triple(70, 10400, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

        val metrics = BackgroundDataStage(fake).run(fake, dryRun = false).perUserMetrics.single()
        assertEquals(0, metrics.failedCount)
        assertEquals(1, metrics.expectedSkippedCount)
        assertEquals(1, metrics.breakdownByKey[BackgroundDataStage.UNRESTRICTED_DATA_KEY])
        assertEquals(1, metrics.breakdownByKey["RUN_ANY_IN_BACKGROUND"])
        assertEquals(1, metrics.alreadyCleanCount)
        assertEquals(PermissionFlagConstants.NETWORK_POLICY_ALLOW_METERED_BACKGROUND, fake.uidNetPolicies[10400])
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(70, 10400, app.packageName))
    }

    @Test
    fun backgroundDataStageCountsAPolicyChangeOnlyWhenTheReadBackShowsIt() {
        val fake = FakeDeviceGateways()
        val honoured = app("com.example.sync", 10400)
        val ignored = app("com.example.stuck", 10401)
        val sharing = app("com.example.stuck.too", 10401)
        val unreadable = app("com.example.unreadable", 10402)
        fake.packagesByUser[0] = mutableListOf(honoured, ignored, sharing, unreadable)
        fake.uidNetPolicies[10400] = PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND
        fake.uidNetPolicies[10401] = PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND
        fake.netPolicyChangeIgnored.add(10401)
        fake.failCalls("getUidPolicy(10402")

        val metrics = BackgroundDataStage(fake).run(fake, dryRun = false).perUserMetrics.single()

        assertEquals(1, metrics.breakdownByKey[BackgroundDataStage.UNRESTRICTED_DATA_KEY])
        assertEquals(2, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.stuck (uid=10401, netpolicy) -> policy stayed at 0x1 after the change",
                "com.example.unreadable (uid=10402, netpolicy) -> IllegalStateException: simulated failure",
            ),
            metrics.errorSamples,
        )
        // The uid two packages share is written once.
        assertEquals(1, fake.mutatingCalls.count { it.startsWith("setUidPolicy(10401") })
    }

    @Test
    fun autoRevokeStageUsesInvertedModeIgnoredFallbackSeparatesCoreUidsAndUnhibernates() {
        val fake = FakeDeviceGateways()
        val app = app("com.example.rare", 10401)
        val core = InstalledAppDescriptor("com.android.system", 0, 1000, isSystemApp = true, targetSdkVersion = 37)
        fake.packagesByUser[0] = mutableListOf(app, core)
        fake.autoRevokePermMgrRejects.add(app.packageName)
        fake.hibernatingByUser.add(Pair(0, app.packageName))
        fake.hibernatingGlobally.add(app.packageName)

        val metrics = AutoRevokeHibernationStage(fake, fake).run(fake, dryRun = false).perUserMetrics.single()
        assertEquals(0, metrics.failedCount)
        assertEquals(1, metrics.expectedSkippedCount)
        assertEquals(
            mapOf(
                AutoRevokeHibernationStage.AUTO_REVOKE_EXEMPT_KEY to 1,
                AutoRevokeHibernationStage.UNHIBERNATE_USER_KEY to 1,
                AutoRevokeHibernationStage.UNHIBERNATE_GLOBAL_KEY to 1,
                AutoRevokeHibernationStage.EXEMPT_FROM_HIBERNATION_KEY to 1,
            ),
            metrics.breakdownByKey,
        )
        assertTrue(fake.isAutoRevokeExempted(app.packageName, 0))
        assertEquals(PermissionFlagConstants.MODE_IGNORED, fake.checkOperation(97, app.uid, app.packageName))
        assertFalse(fake.isHibernatingForUser(app.packageName, 0))
        assertFalse(fake.isHibernatingGlobally(app.packageName))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(129, app.uid, app.packageName))
    }

    @Test
    fun autoRevokeStageWakesAGloballyHibernatingPackageThatOnlyASecondaryUserHas() {
        val fake = FakeDeviceGateways()
        val shared = app("com.example.both", 10401)
        val workOnly = app("com.example.work", 1_010_402, userId = 10)
        fake.packagesByUser[0] = mutableListOf(shared)
        fake.packagesByUser[10] = mutableListOf(shared.copy(userId = 10, uid = 1_010_401), workOnly)
        fake.hibernatingGlobally.add(shared.packageName)
        fake.hibernatingGlobally.add(workOnly.packageName)

        val result = AutoRevokeHibernationStage(fake, fake).run(fake, dryRun = false)

        assertFalse(fake.isHibernatingGlobally(shared.packageName))
        assertFalse(fake.isHibernatingGlobally(workOnly.packageName))
        // The device-wide state is settled once per package, with the first user that has it.
        val globalWakes = result.perUserMetrics.map { metrics ->
            metrics.breakdownByKey[AutoRevokeHibernationStage.UNHIBERNATE_GLOBAL_KEY]
        }
        assertEquals(listOf(1, 1), globalWakes)
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("setHibernatingGlobally(") })
    }

    @Test
    fun autoRevokeStageCountsAnUnsupportedHibernationSetterAndFailedReadsAsFailures() {
        val fake = FakeDeviceGateways()
        val sleeping = app("com.example.sleeping", 10401)
        val unreadable = app("com.example.unreadable", 10402)
        fake.packagesByUser[0] = mutableListOf(sleeping, unreadable)
        fake.autoRevokeExempted.add(Pair(0, sleeping.packageName))
        fake.hibernatingByUser.add(Pair(0, sleeping.packageName))
        fake.hibernationSettersSupported = false
        fake.failCalls("isAutoRevokeExempted(com.example.unreadable")
        fake.failCalls("isHibernatingForUser(com.example.unreadable")
        fake.failCalls("isHibernatingGlobally(com.example.unreadable")

        val audit = AutoRevokeHibernationStage(fake, fake).run(fake, dryRun = true).perUserMetrics.single()
        assertEquals(1, audit.breakdownByKey[AutoRevokeHibernationStage.UNHIBERNATE_USER_KEY])
        assertEquals(3, audit.failedCount)

        val grant = AutoRevokeHibernationStage(fake, fake).run(fake, dryRun = false).perUserMetrics.single()
        assertNull(grant.breakdownByKey[AutoRevokeHibernationStage.UNHIBERNATE_USER_KEY])
        assertEquals(4, grant.failedCount)
        assertEquals(
            "com.example.sleeping (unhibernate user) -> UnsupportedOperationException: " +
                "setHibernatingForUser is unavailable",
            grant.errorSamples.first(),
        )
        assertTrue(Pair(0, sleeping.packageName) in fake.hibernatingByUser)
    }

    @Test
    fun autoRevokeStageReportsWhyAPackageStayedUnexempted() {
        val fake = FakeDeviceGateways()
        val app = app("com.example.rare", 10401)
        fake.packagesByUser[0] = mutableListOf(app)
        fake.autoRevokePermMgrRejects.add(app.packageName)
        fake.failCalls("setMode(97") { SecurityException("appops said no") }

        val metrics = AutoRevokeHibernationStage(fake, fake).run(fake, dryRun = false).perUserMetrics.single()

        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.rare (uid=10401) remained not auto-revoke exempted " +
                    "(the permission service declined; SecurityException: appops said no)",
            ),
            metrics.errorSamples,
        )
    }

    @Test
    fun restrictedSettingsStageClearsEcmAndGrantsAppOp119WithApi33Fallback() {
        val fake = FakeDeviceGateways()
        val app = app("com.example.sideload", 10402)
        fake.packagesByUser[0] = mutableListOf(app)
        fake.ecmRestricted.add(Pair(0, app.packageName))

        val result = RestrictedSettingsStage(fake).run(fake, dryRun = false)
        assertEquals(0, result.totalFailed())
        assertEquals(
            mapOf(RestrictedSettingsStage.ECM_KEY to 1, RestrictedSettingsStage.RESTRICTED_SETTINGS_KEY to 1),
            result.perUserMetrics.single().breakdownByKey,
        )
        assertFalse(
            fake.isRestricted(app.packageName, PermissionFlagConstants.ECM_PROBE_SETTING_NOTIFICATION_ACCESS, 0),
        )
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(119, app.uid, app.packageName))

        // Without the ECM service only the op is handled.
        val legacy = FakeDeviceGateways().apply {
            ecmSupportedFlag = false
            packagesByUser[0] = mutableListOf(app)
        }
        val legacyResult = RestrictedSettingsStage(legacy).run(legacy, dryRun = false)
        assertEquals(1, legacyResult.totalActionable())
        assertTrue(legacy.calls.none { it.startsWith("isRestricted(") || it.startsWith("clearRestriction(") })
    }

    @Test
    fun restrictedSettingsStageBlamesNoAppForWhatACallFromAnUnknownNumberLocks() {
        val fake = FakeDeviceGateways()
        val app = app("com.example.ordinary", 10402)
        fake.packagesByUser[0] = mutableListOf(app)
        fake.pkgOpModes[Triple(119, app.uid, app.packageName)] = PermissionFlagConstants.MODE_ALLOWED
        // What Android 16 keeps from every app until such a call is over.
        fake.ecmSettingsLockedForEveryone +=
            listOf("android:bind_accessibility_service", "android:request_install_packages")

        val audit = RestrictedSettingsStage(fake).run(fake, dryRun = true).perUserMetrics.single()

        assertEquals(1, audit.alreadyCleanCount)
        assertEquals(0, audit.actionableCount)
    }

    @Test
    fun restrictedSettingsStageCountsFailedEcmReadsAndRestrictionsThatStay() {
        val fake = FakeDeviceGateways()
        val stuck = app("com.example.stuck", 10402)
        val unreadable = app("com.example.unreadable", 10403)
        val unreadableWithOp = app("com.example.unreadable.allowed", 10404)
        fake.packagesByUser[0] = mutableListOf(stuck, unreadable, unreadableWithOp)
        fake.ecmRestricted.add(Pair(0, stuck.packageName))
        fake.pkgOpModes[Triple(119, unreadableWithOp.uid, unreadableWithOp.packageName)] =
            PermissionFlagConstants.MODE_ALLOWED
        fake.failCalls("clearRestriction(com.example.stuck") { SecurityException("not allowed to clear") }
        fake.failCalls("isRestricted(com.example.unreadable")

        val metrics = RestrictedSettingsStage(fake).run(fake, dryRun = false).perUserMetrics.single()

        assertEquals(3, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.stuck remained ECM restricted (SecurityException: not allowed to clear)",
                "com.example.unreadable (ECM) -> IllegalStateException: simulated failure",
                "com.example.unreadable.allowed (ECM) -> IllegalStateException: simulated failure",
            ),
            metrics.errorSamples,
        )
        assertNull(metrics.breakdownByKey[RestrictedSettingsStage.ECM_KEY])
        assertEquals(2, metrics.breakdownByKey[RestrictedSettingsStage.RESTRICTED_SETTINGS_KEY])
        // A package whose restriction state could not be read is not clean, even with its op already allowed.
        assertEquals(0, metrics.alreadyCleanCount)
    }

    @Test
    fun batteryWhitelistStageCountsAPackageFromTheListReadBackAfterTheBatchAdd() {
        val fake = FakeDeviceGateways()
        val added = app("com.example.alarm", 10403)
        val listed = app("com.example.listed", 10404)
        val unknown = app("com.example.gone", 10405)
        fake.packagesByUser[0] = mutableListOf(added, listed, unknown)
        fake.powerWhitelist.add(listed.packageName)
        fake.unknownToDeviceIdle.add(unknown.packageName)

        val audit = BatteryWhitelistStage(fake).run(fake, dryRun = true).perUserMetrics.single()
        assertEquals(2, audit.breakdownByKey[BatteryWhitelistStage.WHITELIST_KEY])
        assertEquals(1, audit.alreadyCleanCount)
        assertTrue(fake.mutatingCalls.isEmpty())

        fake.calls.clear()
        val metrics = BatteryWhitelistStage(fake).run(fake, dryRun = false).perUserMetrics.single()
        assertEquals(1, metrics.breakdownByKey[BatteryWhitelistStage.WHITELIST_KEY])
        assertEquals(3, metrics.breakdownByKey[BatteryWhitelistStage.POWER_EXEMPT_KEY])
        assertEquals(1, metrics.alreadyCleanCount)
        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.gone (deviceidle) -> not on the whitelist after the add " +
                    "(the platform accepted 1 of 2 names)",
            ),
            metrics.errorSamples,
        )
        assertEquals(setOf("com.example.alarm", "com.example.listed"), fake.powerWhitelist)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(128, added.uid, added.packageName))
        // One batch for the pending packages, one read before it and one after it.
        assertEquals(
            listOf("addPowerSaveWhitelistApps(com.example.alarm,com.example.gone)"),
            fake.mutatingCalls.filter { it.startsWith("addPowerSaveWhitelistApps(") },
        )
        assertEquals(2, fake.calls.count { it == "getFullPowerWhitelist()" })
    }

    @Test
    fun batteryWhitelistStageSettlesEachPackageOnceAcrossUsers() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            app("com.example.both", 10403),
            app("com.example.listed", 10404),
        )
        fake.packagesByUser[10] = mutableListOf(
            app("com.example.both", 1_010_403, userId = 10),
            app("com.example.listed", 1_010_404, userId = 10),
            app("com.example.work", 1_010_405, userId = 10),
        )
        fake.powerWhitelist.add("com.example.listed")

        val audit = BatteryWhitelistStage(fake).run(fake, dryRun = true)
        assertEquals(listOf(1, 1), audit.perUserMetrics.map { it.breakdownByKey[BatteryWhitelistStage.WHITELIST_KEY] })
        assertEquals(listOf(1, 0), audit.perUserMetrics.map { it.alreadyCleanCount })

        val grant = BatteryWhitelistStage(fake).run(fake, dryRun = false)
        assertEquals(listOf(1, 1), grant.perUserMetrics.map { it.breakdownByKey[BatteryWhitelistStage.WHITELIST_KEY] })
        assertEquals(listOf(1, 0), grant.perUserMetrics.map { it.alreadyCleanCount })
        assertEquals(0, grant.totalFailed())
        assertEquals(
            listOf("addPowerSaveWhitelistApps(com.example.both)", "addPowerSaveWhitelistApps(com.example.work)"),
            fake.mutatingCalls.filter { it.startsWith("addPowerSaveWhitelistApps(") },
        )
        // The power exemption op is per uid, so it is still handled for every user.
        val exemptionsPerUser = grant.perUserMetrics.map { it.breakdownByKey[BatteryWhitelistStage.POWER_EXEMPT_KEY] }
        assertEquals(listOf(2, 3), exemptionsPerUser)
    }

    @Test
    fun batteryWhitelistStageSubmitsInChunksAndFailsOnlyThePackagesOfAFailedChunk() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = (0 until 250).mapTo(ArrayList()) { index ->
            app("com.example.app$index", 10_000 + index)
        }
        fake.failCalls("addPowerSaveWhitelistApps(com.example.app100,") { IllegalStateException("binder said no") }

        val metrics = BatteryWhitelistStage(fake).run(fake, dryRun = false).perUserMetrics.single()

        val chunkSizes = fake.mutatingCalls
            .filter { it.startsWith("addPowerSaveWhitelistApps(") }
            .map { call -> call.count { it == ',' } + 1 }
        assertEquals(listOf(100, 100, 50), chunkSizes)
        assertEquals(150, metrics.breakdownByKey[BatteryWhitelistStage.WHITELIST_KEY])
        assertEquals(100, metrics.failedCount)
        assertEquals(
            "com.example.app100 (deviceidle) -> not on the whitelist after the add " +
                "(the platform accepted 150 of 250 names; IllegalStateException: binder said no)",
            metrics.errorSamples.first(),
        )
        // One read before the chunks and one after all of them.
        assertEquals(2, fake.calls.count { it == "getFullPowerWhitelist()" })
    }

    @Test
    fun batteryWhitelistStageSkipsTheWhitelistButStillHandlesTheOpWhenTheFirstReadFails() {
        val fake = FakeDeviceGateways()
        for (userId in listOf(0, 10)) {
            fake.packagesByUser[userId] = mutableListOf(
                InstalledAppDescriptor(
                    packageName = "com.example.alarm",
                    userId = userId,
                    uid = userId * 100_000 + 10403,
                    isSystemApp = false,
                    targetSdkVersion = 36,
                ),
            )
        }
        fake.failCalls("getFullPowerWhitelist(")

        val result = BatteryWhitelistStage(fake).run(fake, dryRun = false)

        assertEquals(listOf(1, 0), result.perUserMetrics.map { it.failedCount })
        assertEquals(
            listOf("deviceidle whitelist -> IllegalStateException: simulated failure"),
            result.perUserMetrics.first().errorSamples,
        )
        assertTrue(result.perUserMetrics.all { it.breakdownByKey[BatteryWhitelistStage.WHITELIST_KEY] == null })
        assertTrue(result.perUserMetrics.all { it.breakdownByKey[BatteryWhitelistStage.POWER_EXEMPT_KEY] == 1 })
        assertTrue(fake.mutatingCalls.none { it.startsWith("addPowerSaveWhitelistApps(") })
        assertEquals(1, fake.calls.count { it == "getFullPowerWhitelist()" })
    }

    @Test
    fun skipsCoreSystemUidsConsistentlyAcrossAuditAndGrantInStages5Through8() {
        val fake = FakeDeviceGateways()
        val core = InstalledAppDescriptor(
            packageName = "android",
            userId = 0,
            uid = 1000,
            isSystemApp = true,
            targetSdkVersion = 37,
            isPersistent = true,
        )
        fake.packagesByUser[0] = mutableListOf(core)

        val stages = listOf(
            BackgroundDataStage(fake),
            AutoRevokeHibernationStage(fake, fake),
            RestrictedSettingsStage(fake),
            BatteryWhitelistStage(fake),
        )
        for (stage in stages) {
            val audit = stage.run(fake, dryRun = true)
            val grant = stage.run(fake, dryRun = false)

            assertEquals("Stage ${stage.stageId} audit actionable mismatch", 0, audit.totalActionable())
            assertEquals("Stage ${stage.stageId} grant actionable mismatch", 0, grant.totalActionable())
            assertEquals(1, audit.perUserMetrics.single().expectedSkippedCount)
            assertEquals(1, grant.perUserMetrics.single().expectedSkippedCount)
        }
        assertFalse("android" in fake.getFullPowerWhitelist())
        assertTrue(fake.mutatingCalls.isEmpty())
        assertTrue(fake.calls.none { it.startsWith("checkOperation") })
    }

    private fun app(packageName: String, uid: Int, userId: Int = 0) = InstalledAppDescriptor(
        packageName = packageName,
        userId = userId,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = 36,
    )

    private fun PermissionStage.run(fake: FakeDeviceGateways, dryRun: Boolean): StageExecutionResult =
        execute(fake.stageContext(RunConfiguration(dryRun = dryRun))) { _, _, _ -> }
}
