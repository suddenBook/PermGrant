package io.github.suddenbook.permgrant.root.engine

import android.os.DeadObjectException
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.model.StageToggleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies end-to-end BatchPermissionEngine orchestration, exclusion filtering, progress streaming,
 * cancellation handling, the abort on a dead SystemServer, and post-grant AppOps persistence flushing.
 */
class BatchPermissionEngineTest {
    @Test
    fun skipsAppOpsFlushOnAuditAndFlushesOnMutatingRunRespectingExclusions() {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10)
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("com.example.keep", 0, 10500, false, 36, listOf("android.permission.CAMERA")),
            InstalledAppDescriptor("com.example.excluded", 0, 10501, false, 36, listOf("android.permission.CAMERA")),
        )
        fake.packagesByUser[10] = mutableListOf(
            InstalledAppDescriptor("com.example.work", 10, 1_010_502, false, 36, listOf("android.permission.CAMERA")),
        )

        var clock = 1_000L
        val engine = BatchPermissionEngine(
            userGateway = fake,
            packageGateway = fake,
            permissionGateway = fake,
            appOpsGateway = fake,
            appOpsPersistenceGateway = fake,
            stages = listOf(
                RuntimePermissionStage(fake, fake),
                AppOpsStage(fake),
            ),
            nowMs = { clock.also { clock += 50L } },
        )

        val scope = GrantScopeConfig(
            includeThirdParty = true,
            includeSystem = false,
            allRunningUsers = true,
            excludedPackages = setOf("com.example.excluded"),
        )
        val toggles = StageToggleConfig(
            runtimePermissions = true,
            appOps = true,
            notifications = false,
            notificationAccess = false,
            backgroundData = false,
            autoRevokeHibernation = false,
            restrictedSettings = false,
            batteryWhitelist = false,
        )

        // Audit run must NOT flush AppOps
        val auditReport = engine.execute(RunConfiguration(scope, toggles, dryRun = true))
        assertTrue(auditReport.dryRun)
        assertFalse(auditReport.appOpsFlushed)
        assertEquals(0, fake.flushCallCount)
        assertEquals(listOf(0, 10), auditReport.userIds)

        // Mutating run must emit progress, exclude com.example.excluded, and flush AppOps once
        val progressEvents = ArrayList<StageProgressUpdate>()
        val grantReport = engine.execute(
            config = RunConfiguration(scope, toggles, dryRun = false),
            onProgress = { progressEvents.add(it) },
        )
        assertFalse(grantReport.dryRun)
        assertFalse(grantReport.cancelled)
        assertFalse(grantReport.aborted)
        assertTrue(grantReport.appOpsFlushed)
        assertEquals(1, fake.flushCallCount)
        assertTrue(progressEvents.isNotEmpty())
        assertTrue(Triple(0, "com.example.keep", "android.permission.CAMERA") in fake.grantedPermissions)
        assertTrue(Triple(10, "com.example.work", "android.permission.CAMERA") in fake.grantedPermissions)
        assertFalse(Triple(0, "com.example.excluded", "android.permission.CAMERA") in fake.grantedPermissions)
    }

    @Test
    fun stopsCooperativelyWhenCancelled() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("com.example.one", 0, 10510, false, 36, listOf("android.permission.CAMERA")),
        )
        val engine = engineWith(fake, RuntimePermissionStage(fake, fake))
        val report = engine.execute(
            config = RunConfiguration(dryRun = false),
            isCancelled = { true },
        )
        assertTrue(report.cancelled)
        assertTrue(report.stageResults.isEmpty())
        assertFalse(report.appOpsFlushed)
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun stopsWithinOnePackageOfACancelRequestAndStillPersistsWhatItChanged() {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10)
        for (userId in listOf(0, 10)) {
            fake.packagesByUser[userId] = (0 until 5).mapTo(ArrayList()) { index ->
                InstalledAppDescriptor(
                    packageName = "com.example.app$index",
                    userId = userId,
                    uid = userId * 100_000 + 10_600 + index,
                    isSystemApp = false,
                    targetSdkVersion = 36,
                    requestedPermissions = listOf("android.permission.CAMERA"),
                )
            }
        }
        val engine = engineWith(fake, RuntimePermissionStage(fake, fake), NotificationStage(fake))

        // The request arrives while the third package of the first stage is being handled.
        val report = engine.execute(
            config = RunConfiguration(dryRun = false),
            isCancelled = { fake.grantCallOrder.size >= 3 },
        )

        assertTrue(report.cancelled)
        assertEquals(listOf(StageId.RUNTIME_PERMISSIONS), report.stageResults.map { it.stageId })
        val reached = report.stageResults.single().perUserMetrics.single()
        assertEquals(0, reached.userId)
        assertEquals(3, reached.packagesEvaluated)
        assertEquals(3, reached.actionableCount)
        assertEquals(3, fake.grantedPermissions.size)
        assertTrue(fake.mutatingCalls.none { it.startsWith("setNotificationsEnabledForPackage(") })
        assertTrue(report.appOpsFlushed)
        assertEquals(1, fake.flushCallCount)
    }

    @Test
    fun doesNotReportARunAsCancelledWhenTheRequestArrivesAfterItsLastPackage() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("com.example.one", 0, 10510, false, 36, listOf("android.permission.CAMERA")),
            InstalledAppDescriptor("com.example.two", 0, 10511, false, 36, listOf("android.permission.CAMERA")),
        )
        val engine = engineWith(fake, RuntimePermissionStage(fake, fake))

        // The request arrives while the last package of the last stage is being handled.
        val report = engine.execute(
            config = RunConfiguration(dryRun = false),
            isCancelled = { fake.grantCallOrder.size >= 2 },
        )

        assertFalse(report.cancelled)
        assertEquals(2, report.stageResults.single().perUserMetrics.single().packagesEvaluated)
        assertEquals(2, fake.grantedPermissions.size)
        assertTrue(report.appOpsFlushed)
    }

    @Test
    fun abortsTheRunWithoutPersistenceWhenSystemServerDies() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("com.example.one", 0, 10510, false, 36, listOf("android.permission.CAMERA")),
            InstalledAppDescriptor("com.example.two", 0, 10511, false, 36, listOf("android.permission.CAMERA")),
        )
        // SystemServer dies on the first call the second stage makes.
        fake.failCalls("areNotificationsEnabledForPackage(") { DeadObjectException() }
        val engine = engineWith(
            fake,
            RuntimePermissionStage(fake, fake),
            NotificationStage(fake),
            BackgroundDataStage(fake),
        )

        val report = engine.execute(RunConfiguration(dryRun = false))

        assertTrue(report.aborted)
        assertFalse(report.cancelled)
        // The interrupted stage is kept with what it had counted, which here is nothing yet.
        assertEquals(
            listOf(StageId.RUNTIME_PERMISSIONS, StageId.NOTIFICATIONS),
            report.stageResults.map { it.stageId },
        )
        assertEquals(2, report.stageResults[0].totalActionable())
        assertEquals(0, report.stageResults[1].perUserMetrics.single().packagesEvaluated)
        assertEquals(1, report.warnings.size)
        assertTrue(report.warnings.single().startsWith("Run aborted, remaining work skipped: SystemServer died"))
        assertFalse(report.appOpsFlushed)
        assertEquals(0, fake.flushCallCount)
        assertEquals(1, fake.calls.count { it.startsWith("areNotificationsEnabledForPackage(") })
        assertTrue(fake.calls.none { it.startsWith("getUidPolicy(") })
    }

    @Test
    fun keepsTheChangesOfTheStageThatWasRunningWhenSystemServerDied() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("com.example.one", 0, 10510, false, 36, listOf("android.permission.CAMERA")),
            InstalledAppDescriptor("com.example.two", 0, 10511, false, 36, listOf("android.permission.CAMERA")),
        )
        // The first package is granted, then SystemServer dies on the first read for the second one.
        fake.failCalls("checkPermission(android.permission.CAMERA, com.example.two,") { DeadObjectException() }
        val engine = engineWith(fake, RuntimePermissionStage(fake, fake), NotificationStage(fake))

        val report = engine.execute(RunConfiguration(dryRun = false))

        assertTrue(report.aborted)
        val interrupted = report.stageResults.single()
        assertEquals(StageId.RUNTIME_PERMISSIONS, interrupted.stageId)
        assertEquals(1, interrupted.totalActionable())
        assertEquals(1, interrupted.perUserMetrics.single().packagesEvaluated)
        assertTrue(Triple(0, "com.example.one", "android.permission.CAMERA") in fake.grantedPermissions)
        assertEquals(0, fake.flushCallCount)
    }

    @Test
    fun leavesUidWideSettingsAloneWhenAnExcludedPackageSharesTheUid() {
        val fake = FakeDeviceGateways()
        val excluded = InstalledAppDescriptor("com.example.shared.kept.out", 0, 10_702, false, 36)
        val inScope = InstalledAppDescriptor("com.example.shared.in", 0, 10_702, false, 36)
        val alone = InstalledAppDescriptor("com.example.alone", 0, 10_703, false, 36, hasDedicatedUid = true)
        fake.packagesByUser[0] = mutableListOf(excluded, inScope, alone)
        val engine = engineWith(fake, BackgroundDataStage(fake), BatteryWhitelistStage(fake))
        val config = RunConfiguration(
            scope = GrantScopeConfig(excludedPackages = setOf(excluded.packageName)),
            stages = EVERYTHING_ENABLED,
            dryRun = false,
        )

        val report = engine.execute(config)

        // A network policy and a Doze exemption apply to the whole uid, so they would reach the excluded package.
        assertTrue(fake.mutatingCalls.none { it.startsWith("setUidPolicy(10702,") })
        assertTrue(fake.mutatingCalls.any { it.startsWith("setUidPolicy(10703,") })
        assertEquals(
            listOf("addPowerSaveWhitelistApps(com.example.alone)"),
            fake.mutatingCalls.filter { it.startsWith("addPowerSaveWhitelistApps(") },
        )
        for (stage in report.stageResults) {
            val metrics = stage.perUserMetrics.single()
            assertEquals(1, metrics.breakdownByKey[BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY])
            assertEquals(0, metrics.failedCount)
        }
    }

    @Test
    fun keepsAnExcludedPackageOffTheDozeWhitelistWhenOnlyAnotherUserHasIt() {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10)
        val inScope = InstalledAppDescriptor("com.example.shared.in", 0, 10_702, false, 36)
        val alone = InstalledAppDescriptor("com.example.alone", 0, 10_703, false, 36, hasDedicatedUid = true)
        val excluded = InstalledAppDescriptor("com.example.shared.kept.out", 10, 1_010_702, false, 36)
        fake.packagesByUser[0] = mutableListOf(inScope, alone)
        fake.packagesByUser[10] = mutableListOf(excluded)
        val engine = engineWith(fake, BackgroundDataStage(fake), BatteryWhitelistStage(fake))
        val config = RunConfiguration(
            scope = GrantScopeConfig(allRunningUsers = true, excludedPackages = setOf(excluded.packageName)),
            stages = EVERYTHING_ENABLED,
            dryRun = false,
        )

        val (backgroundData, battery) = engine.execute(config).stageResults.map { it.perUserMetrics.first() }

        // A Doze exemption goes by the app id, which every user shares, so it would reach the excluded package.
        assertEquals(
            listOf("addPowerSaveWhitelistApps(com.example.alone)"),
            fake.mutatingCalls.filter { it.startsWith("addPowerSaveWhitelistApps(") },
        )
        assertEquals(1, battery.breakdownByKey[BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY])
        // A network policy belongs to the uid of a single user and stays clear of it.
        assertTrue(fake.mutatingCalls.any { it.startsWith("setUidPolicy(10702,") })
        assertFalse(BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY in backgroundData.breakdownByKey)
    }

    @Test
    fun keepsTheNotificationsOfAnAppOffForTheUserAloneWhoHidThem() {
        val (fake, engine) = deviceOnWhichUser10HidesAnApp()

        for (dryRun in listOf(true, false)) {
            val report = engine.execute(RunConfiguration(dryRun = dryRun))

            assertEquals(emptyList<String>(), report.warnings)
            for (stage in report.stageResults) {
                val (owner, hiding) = stage.perUserMetrics
                assertEquals("${stage.stageId}", 1, owner.actionableCount)
                assertEquals("${stage.stageId}", mapOf(NotificationStage.HIDDEN_KEY to 1), hiding.breakdownByKey)
                assertEquals("${stage.stageId}", 0, hiding.actionableCount)
            }
        }
        assertTrue(fake.mutatingCalls.none { "com.example.bank" in it && ("1010530" in it || ", 10)" in it) })
    }

    @Test
    fun treatsAllAppsAlikeWhenItCannotFindOutWhichAreHidden() {
        val (fake, engine) = deviceOnWhichUser10HidesAnApp()
        fake.failCalls("listPackagesWithHiddenNotifications(10")

        val report = engine.execute(RunConfiguration(dryRun = false))

        assertEquals(
            listOf("User 10 hidden apps query failed, none counts as hidden: IllegalStateException: simulated failure"),
            report.warnings,
        )
        for (stage in report.stageResults) {
            assertEquals("${stage.stageId}", listOf(1, 1), stage.perUserMetrics.map { it.actionableCount })
        }
    }

    @Test
    fun reportsProgressAcrossTheUsersOfAStageWithoutEverGoingBackwards() {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10, 11)
        for ((userId, count) in listOf(0 to 4, 10 to 0, 11 to 3)) {
            fake.packagesByUser[userId] = (0 until count).mapTo(ArrayList()) { index ->
                InstalledAppDescriptor("com.example.app$index", userId, userId * 100_000 + 10_600 + index, false, 36)
            }
        }
        val engine = engineWith(fake, NotificationStage(fake), BackgroundDataStage(fake))
        val progress = ArrayList<StageProgressUpdate>()

        engine.execute(RunConfiguration(dryRun = true), onProgress = { progress.add(it) })

        for (stageIndex in 0..1) {
            val ofStage = progress.filter { it.stageIndex == stageIndex }
            // Four packages, one unit for the user without packages, three packages.
            assertTrue(ofStage.all { it.totalPackages == 8 })
            assertEquals(ofStage.map { it.processedPackages }.sorted(), ofStage.map { it.processedPackages })
            assertEquals(8, ofStage.last().processedPackages)
            assertEquals(listOf(0, 10, 11), ofStage.map { it.currentUserId }.distinct())
        }
    }

    @Test
    fun abortsBeforeAnyStageWhenSystemServerIsAlreadyDeadWhileLoadingPackages() {
        val fake = FakeDeviceGateways()
        fake.failCalls("getInstalledPackages(") { DeadObjectException() }
        val engine = engineWith(fake, RuntimePermissionStage(fake, fake))

        val report = engine.execute(RunConfiguration(dryRun = false))

        assertTrue(report.aborted)
        assertTrue(report.stageResults.isEmpty())
        assertEquals(0, fake.flushCallCount)
    }

    @Test
    fun reportsFailedPreloadQueriesAsWarningsAndLeavesOpsOfUnresolvedPermissionsAlone() {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10)
        val declaring = InstalledAppDescriptor(
            packageName = "com.example.settings",
            userId = 0,
            uid = 10520,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = listOf("android.permission.WRITE_SETTINGS"),
        )
        fake.packagesByUser[0] = mutableListOf(declaring)
        fake.failCalls("getInstalledPackages(10") { SecurityException("user 10 is locked") }
        fake.failCalls("isDangerousPermission(android.permission.WRITE_SETTINGS")
        val engine = engineWith(fake, AppOpsStage(fake))

        val report = engine.execute(RunConfiguration(dryRun = false))

        assertEquals(
            listOf(
                "User 10 package query failed: SecurityException: user 10 is locked",
                "Protection lookup failed for 1 permission(s), their ops are left untouched; first: " +
                    "android.permission.WRITE_SETTINGS (IllegalStateException: simulated failure)",
            ),
            report.warnings,
        )
        assertFalse(report.aborted)
        // WRITE_SETTINGS (23) would be granted to a declaring package if its permission had resolved.
        assertTrue(fake.setModeCalls.none { it.first == 23 })
        assertEquals(listOf(1, 0), report.stageResults.single().perUserMetrics.map { it.packagesEvaluated })
    }

    @Test
    fun reportsAStageThatThrowsAsAWarningAndContinuesWithTheNextStage() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("com.example.one", 0, 10510, false, 36, listOf("android.permission.CAMERA")),
        )
        val broken = object : PermissionStage {
            override val stageId = StageId.APP_OPS
            override fun execute(
                context: StageExecutionContext,
                onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
            ): StageExecutionResult = throw IllegalStateException("stage bug")
        }
        val engine = engineWith(fake, broken, RuntimePermissionStage(fake, fake))

        val report = engine.execute(RunConfiguration(dryRun = false))

        assertEquals(listOf("Stage 'AppOps' stopped unexpectedly: IllegalStateException: stage bug"), report.warnings)
        assertEquals(listOf(StageId.RUNTIME_PERMISSIONS), report.stageResults.map { it.stageId })
        assertTrue(report.appOpsFlushed)
    }

    @Test
    fun alwaysProtectsSelfPackageFromMutationAcrossAllStages() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor(SELF_PACKAGE, 0, 10233, false, 37, listOf("android.permission.CAMERA")),
            InstalledAppDescriptor("com.example.other", 0, 10234, false, 37, listOf("android.permission.CAMERA")),
        )
        val engine = allStagesEngine(fake, selfPackageName = SELF_PACKAGE)
        val report = engine.execute(config = RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = false))
        assertEquals(0, report.stageResults.sumOf { it.totalFailed() })
        assertEquals(8, report.stageResults.size)
        assertTrue(Triple(0, "com.example.other", "android.permission.CAMERA") in fake.grantedPermissions)
        assertTrue(fake.mutatingCalls.any { it.contains("com.example.other") })
        assertTrue(fake.calls.none { it.contains(SELF_PACKAGE) || it.contains("10233") })
    }

    @Test
    fun auditsAVariedDeviceWithEveryStageEnabledWithoutASingleMutatingCall() {
        val fake = variedDevice()
        val engine = allStagesEngine(fake)

        val report = engine.execute(RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = true))

        assertEquals(emptyList<String>(), fake.mutatingCalls)
        assertEquals(0, fake.flushCallCount)
        assertFalse(report.appOpsFlushed)
        assertTrue(report.dryRun)
        assertFalse(report.cancelled)
        assertFalse(report.aborted)
        assertEquals(emptyList<String>(), report.warnings)
        assertEquals(StageId.availableOn(isHyperOs = false), report.stageResults.map { it.stageId })
        assertEquals(listOf(0, 10), report.userIds)
        // The audit has to find work in every stage, or it would prove nothing about the paths that write.
        for (stage in report.stageResults) {
            assertTrue("${stage.stageId} found nothing to do", stage.totalActionable() > 0)
            assertEquals("${stage.stageId} reported failures", 0, stage.totalFailed())
        }
    }

    @Test
    fun grantsAVariedDeviceSoThatAFollowingAuditFindsNothingLeftToDo() {
        val fake = variedDevice()
        val engine = allStagesEngine(fake)

        val grant = engine.execute(RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = false))
        assertEquals(emptyList<String>(), grant.warnings)
        for (stage in grant.stageResults) {
            val errors = stage.perUserMetrics.flatMap { it.errorSamples }
            assertEquals("${stage.stageId} failed: $errors", 0, stage.totalFailed())
            assertTrue("${stage.stageId} changed nothing", stage.totalActionable() > 0)
        }
        assertTrue(grant.appOpsFlushed)
        // Nothing but ALLOWED is written on the way to ALLOWED; the one IGNORED is the inverted auto-revoke op.
        val (autoRevokeWrites, otherWrites) = fake.setModeCalls.partition { it.first == 97 }
        assertTrue(autoRevokeWrites.all { it.third == PermissionFlagConstants.MODE_IGNORED })
        assertTrue(otherWrites.all { it.third == PermissionFlagConstants.MODE_ALLOWED })
        assertTrue(fake.setUidModeCalls.all { (_, _, mode) -> mode == PermissionFlagConstants.MODE_ALLOWED })
        // Ops that mirror a runtime permission are never written: CAMERA, COARSE_LOCATION, POST_NOTIFICATION.
        assertTrue(fake.setModeCalls.none { it.first in setOf(0, 11, 26) })
        assertTrue(fake.setUidModeCalls.none { it.first in setOf(0, 11, 26) })

        fake.mutatingCalls.clear()
        val audit = engine.execute(RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = true))
        for (stage in audit.stageResults) {
            assertEquals("${stage.stageId} still has pending work", 0, stage.totalActionable())
            assertEquals(0, stage.totalFailed())
        }
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun asksNoModeOpByOpForPackagesWhoseSnapshotShowsEverythingAllowed() {
        val fake = settledDevice(packageCount = 30)
        val engine = allStagesEngine(fake)

        val audit = engine.execute(RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = true))

        assertEquals(emptyList<String>(), audit.warnings)
        assertEquals(0, audit.stageResults.sumOf { it.totalFailed() })
        // The first twenty packages are checked op by op against the platform; the other ten never are.
        val askedOpByOp = fake.calls
            .filter { it.startsWith("checkOperationRaw(") }
            .map { it.substringAfterLast(", ").removeSuffix(")") }
            .toSet()
        assertEquals((0 until 20).map { "com.example.app$it" }.toSet(), askedOpByOp)
        // One batch read per uid and one per package serve all eight stages.
        assertEquals(30, fake.calls.count { it.startsWith("getUidOpModes(") })
        assertEquals(30, fake.calls.count { it.startsWith("getPackageOpModes(") })
        // Two declared ops and seven permission-less ones are read per package, and all of them are clean.
        assertEquals(30 * 9, audit.stageResults.first { it.stageId == StageId.APP_OPS }.totalAlreadyClean())
    }

    @Test
    fun reportsTheSameResultsWithAndWithoutBatchReads() {
        for (dryRun in listOf(true, false)) {
            val withBatchReads = variedDevice(extraSettledPackages = 25)
            val withoutBatchReads = variedDevice(extraSettledPackages = 25).apply { batchModeReadsSupported = false }
            val config = RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = dryRun)

            val fast = allStagesEngine(withBatchReads).execute(config)
            val slow = allStagesEngine(withoutBatchReads).execute(config)

            assertEquals(emptyList<String>(), fast.warnings)
            assertEquals(emptyList<String>(), slow.warnings)
            assertEquals(slow.stageResults.map { it.perUserMetrics }, fast.stageResults.map { it.perUserMetrics })
            assertEquals(withoutBatchReads.mutatingCalls, withBatchReads.mutatingCalls)
            val rawReads = { device: FakeDeviceGateways -> device.calls.count { it.startsWith("checkOperationRaw(") } }
            assertTrue(rawReads(withBatchReads) < rawReads(withoutBatchReads))
            assertEquals(1, withoutBatchReads.calls.count { it.startsWith("getUidOpModes(") })
        }
    }

    @Test
    fun warnsOnceAndReadsOpByOpForTheRestOfTheRunWhenASnapshotDisagreesWithThePlatform() {
        val suspendedUid = 10_800
        val fake = settledDevice(packageCount = 30).apply { restrictedUids.add(suspendedUid) }
        val reference = settledDevice(packageCount = 30).apply {
            restrictedUids.add(suspendedUid)
            batchModeReadsSupported = false
        }
        val config = RunConfiguration(stages = EVERYTHING_ENABLED, dryRun = true)

        val report = allStagesEngine(fake).execute(config)
        val expected = allStagesEngine(reference).execute(config)

        assertEquals(1, report.warnings.size)
        val warning = report.warnings.single()
        assertTrue(warning, warning.startsWith("AppOps batch reads were switched off for this run: for "))
        assertTrue(warning, warning.contains(" of com.example.app0 (uid 10800) they gave mode 0 where "))
        assertEquals(expected.stageResults.map { it.perUserMetrics }, report.stageResults.map { it.perUserMetrics })
        // After the disagreement no further batch read is issued.
        assertEquals(1, fake.calls.count { it.startsWith("getUidOpModes(") })
    }

    private fun engineWith(fake: FakeDeviceGateways, vararg stages: PermissionStage) = BatchPermissionEngine(
        userGateway = fake,
        packageGateway = fake,
        permissionGateway = fake,
        appOpsGateway = fake,
        appOpsPersistenceGateway = fake,
        stages = stages.toList(),
    )

    /** Two users have the same app, and the engine runs the two stages that bring notifications back. */
    private fun deviceOnWhichUser10HidesAnApp(): Pair<FakeDeviceGateways, BatchPermissionEngine> {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10)
        for (userId in fake.activeUsers) {
            fake.packagesByUser[userId] = mutableListOf(
                InstalledAppDescriptor(
                    packageName = "com.example.bank",
                    userId = userId,
                    uid = userId * 100_000 + 10_530,
                    isSystemApp = false,
                    targetSdkVersion = 36,
                    requestedPermissions = listOf(PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS),
                ),
            )
        }
        fake.hiddenApps.add(10 to "com.example.bank")
        val engine = BatchPermissionEngine(
            userGateway = fake,
            packageGateway = fake,
            permissionGateway = fake,
            appOpsGateway = fake,
            appOpsPersistenceGateway = fake,
            stages = listOf(RuntimePermissionStage(fake, fake), NotificationStage(fake)),
            hiddenAppsGateway = fake,
        )
        return fake to engine
    }

    private fun allStagesEngine(fake: FakeDeviceGateways, selfPackageName: String? = null) = BatchPermissionEngine(
        userGateway = fake,
        packageGateway = fake,
        permissionGateway = fake,
        appOpsGateway = fake,
        appOpsPersistenceGateway = fake,
        stages = StageRunOrder.arrange(
            listOf(
                RuntimePermissionStage(fake, fake),
                AppOpsStage(fake),
                NotificationStage(fake),
                NotificationAccessStage(fake, fake),
                BackgroundDataStage(fake),
                AutoRevokeHibernationStage(fake, fake),
                RestrictedSettingsStage(fake),
                BatteryWhitelistStage(fake),
            ),
            isHyperOs = false,
        ),
        selfPackageName = selfPackageName,
    )

    /**
     * A device with two users on which every stage has something to do, next to packages that must be left alone:
     * a core uid, a persistent system app, packages sharing a uid, and permissions fixed by the system.
     */
    private fun variedDevice(extraSettledPackages: Int = 0): FakeDeviceGateways {
        val fake = FakeDeviceGateways()
        fake.activeUsers = listOf(0, 10)
        for (userId in listOf(0, 10)) {
            val base = userId * 100_000
            val media = InstalledAppDescriptor(
                packageName = "com.example.media",
                userId = userId,
                uid = base + 10_700,
                isSystemApp = false,
                targetSdkVersion = 36,
                requestedPermissions = listOf(
                    "android.permission.CAMERA",
                    "android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.ACCESS_COARSE_LOCATION",
                    "android.permission.READ_SMS",
                    "android.permission.POST_NOTIFICATIONS",
                    "android.permission.MANAGE_EXTERNAL_STORAGE",
                    "android.permission.WAKE_LOCK",
                    "android.permission.ACCESS_WIFI_STATE",
                    PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY,
                ),
                hasDedicatedUid = true,
            )
            val legacy = InstalledAppDescriptor(
                packageName = "com.example.legacy",
                userId = userId,
                uid = base + 10_701,
                isSystemApp = false,
                targetSdkVersion = 28,
                requestedPermissions = listOf("android.permission.SYSTEM_ALERT_WINDOW", "android.permission.WAKE_LOCK"),
                hasDedicatedUid = true,
            )
            val sharedOne = InstalledAppDescriptor("com.example.shared.one", userId, base + 10_702, false, 36)
            val sharedTwo = InstalledAppDescriptor(
                packageName = "com.example.shared.two",
                userId = userId,
                uid = base + 10_702,
                isSystemApp = false,
                targetSdkVersion = 36,
                requestedPermissions = listOf("android.permission.PACKAGE_USAGE_STATS"),
            )
            val systemUi = InstalledAppDescriptor(
                packageName = "com.android.systemui",
                userId = userId,
                uid = base + 10_195,
                isSystemApp = true,
                targetSdkVersion = 37,
                requestedPermissions = listOf("android.permission.SYSTEM_ALERT_WINDOW", "android.permission.CAMERA"),
                isPersistent = true,
                hasDedicatedUid = true,
            )
            val framework = InstalledAppDescriptor(
                packageName = "android",
                userId = userId,
                uid = base + 1000,
                isSystemApp = true,
                targetSdkVersion = 37,
                requestedPermissions = listOf(
                    "android.permission.CAMERA",
                    "android.permission.MANAGE_EXTERNAL_STORAGE",
                ),
                isPersistent = true,
            )
            fake.packagesByUser[userId] = mutableListOf(media, legacy, sharedOne, sharedTwo, systemUi, framework)

            // Runtime permissions: one granted behind a blocking flag, one pinned by the system, the rest pending.
            fake.grantedPermissions.add(Triple(userId, media.packageName, "android.permission.ACCESS_FINE_LOCATION"))
            fake.permissionFlags[Triple(userId, media.packageName, "android.permission.ACCESS_FINE_LOCATION")] =
                PermissionFlagConstants.FLAG_PERMISSION_USER_FIXED
            fake.permissionFlags[Triple(userId, systemUi.packageName, "android.permission.CAMERA")] =
                PermissionFlagConstants.FLAG_PERMISSION_SYSTEM_FIXED

            // AppOps: normal permissions are held, one default-allowed op is stale, one uid mode blocks.
            for (holder in listOf(media, legacy)) {
                fake.grantedPermissions.add(Triple(userId, holder.packageName, "android.permission.WAKE_LOCK"))
            }
            fake.grantedPermissions.add(Triple(userId, media.packageName, "android.permission.ACCESS_WIFI_STATE"))
            fake.pkgOpModes[Triple(40, legacy.uid, legacy.packageName)] = PermissionFlagConstants.MODE_IGNORED
            fake.uidOpModes[Pair(92, media.uid)] = PermissionFlagConstants.MODE_ERRORED
            fake.pkgOpModes[Triple(63, sharedOne.uid, sharedOne.packageName)] = PermissionFlagConstants.MODE_IGNORED

            // Notifications, listeners and DND access.
            fake.notificationsEnabled[Pair(systemUi.uid, systemUi.packageName)] = true
            val enabledListener = ServiceComponentDescriptor(systemUi.packageName, "com.android.systemui.Listener")
            fake.listenerServicesByUser[userId] = listOf(
                ServiceComponentDescriptor(media.packageName, "com.example.media.Listener"),
                enabledListener,
                ServiceComponentDescriptor("com.example.not.in.scope", "com.example.not.in.scope.Listener"),
            )
            fake.enabledListenersByUser[userId] = mutableSetOf(enabledListener)

            // Background data, hibernation and Enhanced Confirmation.
            fake.uidNetPolicies[legacy.uid] = PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND
            fake.autoRevokeExempted.add(Pair(userId, systemUi.packageName))
            fake.autoRevokePermMgrRejects.add(legacy.packageName)
            fake.hibernatingByUser.add(Pair(userId, legacy.packageName))
            fake.ecmRestricted.add(Pair(userId, sharedTwo.packageName))
        }
        fake.hibernatingGlobally.add("com.example.legacy")
        fake.powerWhitelist.add("com.android.systemui")
        if (extraSettledPackages > 0) {
            val settled = settledDevice(extraSettledPackages)
            for (userId in listOf(0, 10)) {
                fake.packagesByUser.getValue(userId).addAll(
                    settled.packagesByUser.getValue(0).map { app ->
                        app.copy(userId = userId, uid = userId * 100_000 + app.uid)
                    },
                )
            }
        }
        return fake
    }

    /**
     * A single-user device of plain third-party packages that need nothing from the AppOps side: no stored mode
     * blocks an op, so only ops whose default is not ALLOWED are left to grant.
     */
    private fun settledDevice(packageCount: Int): FakeDeviceGateways {
        val fake = FakeDeviceGateways()
        val packages = (0 until packageCount).map { index ->
            InstalledAppDescriptor(
                packageName = "com.example.app$index",
                userId = 0,
                uid = 10_800 + index,
                isSystemApp = false,
                targetSdkVersion = 36,
                requestedPermissions = listOf(
                    "android.permission.WAKE_LOCK",
                    "android.permission.SYSTEM_ALERT_WINDOW",
                    "android.permission.CAMERA",
                ),
                hasDedicatedUid = true,
            )
        }
        fake.packagesByUser[0] = packages.toMutableList()
        for (app in packages) {
            fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.WAKE_LOCK"))
            // Every op a stage reads for this package is stored as allowed, as after an earlier grant run.
            for (opCode in listOf(15, 24, 58, 87, 89, 91, 99, 119, 128, 129, 167, 182)) {
                fake.pkgOpModes[Triple(opCode, app.uid, app.packageName)] = PermissionFlagConstants.MODE_ALLOWED
            }
        }
        return fake
    }

    private companion object {
        const val SELF_PACKAGE = "io.github.suddenbook.permgrant"

        val EVERYTHING_ENABLED = StageToggleConfig(
            runtimePermissions = true,
            appOps = true,
            includeUndeclaredAppOps = true,
            includeHazardousAppOps = true,
            notifications = true,
            notificationAccess = true,
            backgroundData = true,
            autoRevokeHibernation = true,
            restrictedSettings = true,
            batteryWhitelist = true,
            hyperOsPermissions = true,
            hyperOsAutostart = true,
            hyperOsBattery = true,
        )
    }
}
