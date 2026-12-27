package io.github.suddenbook.permgrant.root.engine

import android.os.DeadObjectException
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.GrantRecordGateway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies what is put on record for which app and that it only counts once it shows. Above all, a permission manager
 * that takes grants back in return has to be noticed before it has done so to every app, and however a run ends, no app
 * may be left with less than it had without a word about it in the report.
 */
class HyperOsGrantRecordStageTest {
    private val fake = FakeDeviceGateways().apply {
        appOpsCatalog = appOpsCatalog + listOf(
            op(29, "READ_CLIPBOARD"),
            op(30, "WRITE_CLIPBOARD"),
            op(36, "AUDIO_MEDIA_VOLUME"),
            op(4, "READ_CONTACTS", permission = CONTACTS),
            op(133, "USE_FULL_SCREEN_INTENT", permission = FULL_SCREEN),
        )
        dangerousPermissions += CONTACTS
        separatelyLimitedOps += 4
    }
    private var clockMs = 0L

    @Test
    fun anAuditCountsWhatIsAllowedAndWhatIsAboutToBeWithoutAskingForAnyRecord() {
        val app = app("com.example.chat", CAMERA, OVERLAY)
        install(app)

        assertEquals(1, runStage(dryRun = true).actionableCount)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
        val everything = "findMissing(com.example.chat, 0, 12+14+25+26+35+36+38+39+52+55+56+57+59+62)"
        assertTrue(fake.calls.toString(), everything in fake.calls)

        // With the granting stages off, only what the app holds already is worth a record.
        fake.calls.clear()
        fake.grantedPermissions.add(Triple(0, app.packageName, CAMERA))
        runStage(dryRun = true, stages = GRANTING_STAGES_OFF)
        assertTrue(fake.calls.toString(), "findMissing(com.example.chat, 0, 12+35+36+38+39+62)" in fake.calls)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun countsOnThePermissionThatComesWithNotifications() {
        val app = app("com.example.notes", NOTIFY)
        install(app)
        val stages = GRANTING_STAGES_OFF.copy(notifications = true)

        runStage(dryRun = true, stages = stages)
        assertTrue(fake.calls.toString(), "findMissing(com.example.notes, 0, 15+35+36+38+39+62)" in fake.calls)

        // By now a grant run has switched them on, so a permission that is missing was taken back.
        runStage(stages = stages)
        assertEquals(setOf(NOTIFY), heldBy(app))
        assertTrue(15 in numbersOf(app))
    }

    @Test
    fun doesNotHoldOnToNotificationsThatTheUserHides() {
        val app = app("com.example.hidden", CAMERA, NOTIFY).copy(hasHiddenNotifications = true)
        install(app)
        hold(app, CAMERA)
        hold(app, NOTIFY)
        // The Security app takes the permission away with the first message that comes in.
        fake.failCalls("refresh(") {
            takeAway(app, NOTIFY)
            null
        }

        assertEquals(1, runStage().actionableCount)

        assertEquals(setOf(CAMERA), heldBy(app))
        assertTrue(12 in numbersOf(app) && 15 !in numbersOf(app))
    }

    @Test
    fun recordsWhatIsOpenAndLeavesOutWhatIsClosedDeclinedOrNotManaged() {
        val app = app("com.example.modest", CAMERA, "android.permission.INTERNET")
        install(app)
        open(app, 10008, 10004, 10022, 10021)
        fake.manifestFlags[app.packageName] = setOf("do_not_need_get_installed_apps")
        fake.uidOpModes[Pair(29, app.uid)] = PermissionFlagConstants.MODE_FOREGROUND
        fake.uidOpModes[Pair(30, app.uid)] = PermissionFlagConstants.MODE_FOREGROUND

        assertEquals(1, runStage(stages = GRANTING_STAGES_OFF).actionableCount)
        // Autostart, pop-ups, MMS and the media volume, but neither the closed switches nor the ungranted camera.
        assertEquals(setOf(14, 19, 35, 36, 39, 56), numbersOf(app))

        fake.mutatingCalls.clear()
        assertEquals(1, runStage(stages = GRANTING_STAGES_OFF).alreadyCleanCount)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun allowsOnceMoreWhatTheRunAllowedAndAPermissionManagerThatStartedLateTookBack() {
        val app = app("com.example.chat", CAMERA, CONTACTS, OVERLAY, APP_LIST)
        fake.pkgOpModes[Triple(4, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        fake.permissionFlags[Triple(0, app.packageName, CAMERA)] = PermissionFlagConstants.FLAG_PERMISSION_USER_FIXED
        val fixed = "android.permission.ACCESS_FINE_LOCATION"
        val persistent = app("com.miui.core", uid = 10_301, permissions = arrayOf(CAMERA, fixed))
            .copy(isSystemApp = true, isPersistent = true)
        // An app this old keeps its permissions, but a flag says that it must not use them.
        val old = app("com.example.old", CAMERA, uid = 10_302).copy(targetSdkVersion = 22)
        install(app, persistent, old)
        hold(old, CAMERA)
        fake.permissionFlags[Triple(0, old.packageName, CAMERA)] =
            PermissionFlagConstants.FLAG_PERMISSION_REVOKED_COMPAT
        fake.declaredMetaData[persistent.packageName] = setOf("required_permissions")
        fake.permissionFlags[Triple(0, persistent.packageName, fixed)] =
            PermissionFlagConstants.FLAG_PERMISSION_POLICY_FIXED

        val metrics = runStage()

        assertEquals(3, metrics.actionableCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(0, fake.getPermissionFlags(old.packageName, CAMERA, 0))
        val switches = setOf(26, 52, 55, 56, 57, 59)
        assertTrue(numbersOf(app).toString(), numbersOf(app).containsAll(switches + setOf(12, 14, 25, 31)))
        assertEquals(setOf(CAMERA, CONTACTS, APP_LIST), heldBy(app))
        // A permission is of use only with its op and without the flags that block it.
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperationRaw(4, app.uid, app.packageName))
        assertEquals(0, fake.getPermissionFlags(app.packageName, CAMERA, 0))
        val opOfAppList = fake.mutatingCalls.indexOf("setMode(10022, 10300, com.example.chat, 0)")
        val appList = fake.mutatingCalls.indexOf("grantRuntimePermission(com.example.chat, $APP_LIST, 0)")
        assertTrue("$opOfAppList before $appList", opOfAppList in 0 until appList)
        // Other stages open no switch for a persistent process, and what a policy fixed stays as it is.
        assertTrue(numbersOf(persistent).containsAll(setOf(12, 14)))
        assertEquals(emptySet<Int>(), numbersOf(persistent) intersect switches)
        assertEquals(emptyList<String>(), fake.calls.filter { fixed in it && it.startsWith("grantRuntimePermission") })

        assertEquals(3, runStage(dryRun = true).alreadyCleanCount)
    }

    @Test
    fun doesNotGiveUpOnWhatIsTakenBackBeforeItIsChecked() {
        val app = app("com.example.chat", CAMERA)
        install(app)
        fun attempts(call: String) = fake.mutatingCalls.count { it.startsWith(call) }
        // The permission manager is still working off what it decided about the app before.
        fake.failCalls("checkPermission($CAMERA") {
            if (attempts("grantRuntimePermission(") == 1) takeAway(app, CAMERA)
            null
        }
        fake.failCalls("checkOperationRaw(10008") {
            if (attempts("setMode(10008") == 1) close(app, 10008)
            null
        }

        assertEquals(1, runStage().actionableCount)

        assertEquals(setOf(CAMERA), heldBy(app))
        assertTrue(isOpen(app, 10008))
        assertTrue(numbersOf(app).toString(), numbersOf(app).containsAll(setOf(12, 14)))
    }

    @Test
    fun leavesTheClipboardAtTheLimitHyperOsSetsForEveryApp() {
        val limited = app("com.example.limited")
        val unlimited = app("com.example.unlimited", uid = 10_301)
        install(limited, unlimited)
        fun limit(app: InstalledAppDescriptor) {
            fake.uidOpModes[Pair(29, app.uid)] = PermissionFlagConstants.MODE_FOREGROUND
        }
        limit(limited)
        fake.failCalls("record(com.example.unlimited") {
            limit(unlimited)
            null
        }

        val metrics = runStage()

        assertTrue(38 !in numbersOf(limited))
        assertTrue(38 in numbersOf(unlimited))
        assertEquals(emptyList<String>(), fake.mutatingCalls.filter { "Mode(29," in it })
        assertEquals(2, metrics.actionableCount)
        assertEquals(emptyList<String>(), metrics.errorSamples)
    }

    @Test
    fun opensAnOpAgainThatTheRunRemembersAsOpen() {
        // The modes of the first apps are always asked from the platform, those of later ones are remembered.
        val apps = (1..21).map { index -> app("com.example.app$index", OVERLAY, uid = 10_300 + index) }
        install(*apps.toTypedArray())
        apps.forEach { app -> open(app, 24) }
        fake.failCalls("record(com.example.app21") {
            close(apps.last(), 24)
            null
        }

        runStage(stages = GRANTING_STAGES_OFF)

        assertTrue(isOpen(apps.last(), 24))
    }

    @Test
    fun neitherOpensNorRecordsWhatWouldUndoADenialThatIsFixed() {
        val app = app("com.example.managed", APP_LIST)
        install(app)
        fake.permissionFlags[Triple(0, app.packageName, APP_LIST)] =
            PermissionFlagConstants.FLAG_PERMISSION_POLICY_FIXED

        runStage(dryRun = true)
        assertTrue(fake.calls.toString(), fake.calls.none { it.startsWith("findMissing(") && "+57+" in it })

        runStage()
        assertFalse(isOpen(app, 10022))
        assertTrue(numbersOf(app).toString(), 57 !in numbersOf(app) && 59 in numbersOf(app))
    }

    @Test
    fun recordsOnInternationalBuildsOnlyWhatTheirPermissionManagerKeeps() {
        val app = app("com.example.chat", CAMERA)
        install(app)
        fake.isInternational = true
        fake.grantedPermissions.add(Triple(0, app.packageName, CAMERA))
        open(app, 10008, 10021, 10022)

        runStage(stages = GRANTING_STAGES_OFF)

        assertEquals(setOf(14, 56, 62), numbersOf(app))
    }

    @Test
    fun limitsPreinstalledAppsToWhatHyperOsTakesBackFromThem() {
        val ordinary = app("com.android.printspooler").copy(isSystemApp = true)
        val heldBack = app("com.miui.gallery", CAMERA, uid = 10_301).copy(isSystemApp = true)
        val listing = app("com.miui.weather2", CAMERA, uid = 10_302).copy(isSystemApp = true)
        val core = app("com.android.phone").copy(isSystemApp = true, uid = 1001)
        install(ordinary, heldBack, listing, core)
        fake.restrictedSystemApps.add(heldBack.packageName)
        fake.declaredMetaData[listing.packageName] = setOf("required_permissions")
        for (app in listOf(ordinary, heldBack, listing)) {
            fake.grantedPermissions.add(Triple(0, app.packageName, CAMERA))
            open(app, 10008)
        }

        val metrics = runStage()

        assertEquals(emptySet<Int>(), numbersOf(ordinary) + numbersOf(core))
        assertEquals(setOf(14), numbersOf(heldBack))
        assertTrue(numbersOf(listing).containsAll(setOf(12, 14)))
        assertEquals(2, metrics.expectedSkippedCount)

        // International builds revoke nothing from the apps that list their permissions.
        fake.records.clear()
        fake.isInternational = true
        runStage()
        assertEquals(emptySet<Int>(), numbersOf(listing))
    }

    @Test
    fun recordsNothingForAUidThatAnExcludedPackageSharesButKeepsAnEyeOnIt() {
        val partner = app("com.example.partner", CAMERA, FULL_SCREEN)
        install(partner)
        hold(partner, CAMERA)
        // With autostart HyperOS closes what its switch shows, and with windows from the background full screen access.
        val ops = intArrayOf(10008, 10053, 10021, 133)
        open(partner, *ops)
        val partlyScopedUids = setOf(partner.uid)
        val expected = mapOf(BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY to 1)

        val metrics = runStage(stages = GRANTING_STAGES_OFF, partlyScopedUids = partlyScopedUids)

        assertEquals(expected, metrics.breakdownByKey)
        assertEquals(emptyList<String>(), fake.mutatingCalls)

        // A permission manager that has just started takes everything from the app while the others are recorded.
        fake.failCalls("refresh(") {
            takeAway(partner, CAMERA)
            close(partner, *ops)
            null
        }
        val afterLoss = runStage(stages = GRANTING_STAGES_OFF, partlyScopedUids = partlyScopedUids)

        assertEquals(expected, afterLoss.breakdownByKey)
        assertEquals(setOf(CAMERA), heldBy(partner))
        assertTrue(ops.all { opCode -> isOpen(partner, opCode) })
        assertEquals(emptySet<Int>(), numbersOf(partner))
    }

    @Test
    fun saysWhyNoRecordCanBeReadForAUser() {
        install(app("com.example.one"), app("com.example.two", uid = 10_301))
        val expectedKeys = mapOf(
            GrantRecordGateway.Availability.NOT_INSTALLED to HyperOsGrantRecordStage.NO_PERMISSION_MANAGER_KEY,
            GrantRecordGateway.Availability.UNREACHABLE to HyperOsGrantRecordStage.USER_LOCKED_KEY,
        )
        for ((availability, key) in expectedKeys) {
            fake.permissionManagerObstacles[0] = availability
            val metrics = runStage()
            assertEquals(mapOf(key to 2), metrics.breakdownByKey)
            assertEquals(0, metrics.failedCount)
        }

        assertEquals(emptyList<String>(), fake.mutatingCalls)

        fake.failCalls("availability(") { IllegalStateException("still starting") }
        val noAnswer = mapOf(HyperOsGrantRecordStage.NO_ANSWER_KEY to 2)
        assertEquals(noAnswer, runStage(dryRun = true).breakdownByKey)
        assertEquals(emptyList<String>(), fake.mutatingCalls)

        // One that is busy with its own start takes back what the run has allowed, so that is allowed again.
        val metrics = runStage()
        assertEquals(noAnswer, metrics.breakdownByKey)
        assertEquals(
            listOf("user 0 (permission manager) -> IllegalStateException: still starting"),
            metrics.errorSamples,
        )
        assertTrue(fake.packagesByUser.getValue(0).all { app -> isOpen(app, 10008) })
        assertEquals(emptySet<Triple<Int, String, Int>>(), fake.records)
    }

    @Test
    fun countsEachPackageOnceWhenItsRecordCannotBeReadOrIsNotKept() {
        val unknown = app("com.example.unknown")
        val unreadable = app("com.example.unreadable", uid = 10_301)
        val refused = app("com.example.refused", uid = 10_302)
        install(unknown, unreadable, refused)
        fake.unknownToPermissionManager.add(unknown.packageName)
        fake.failCalls("findMissing(com.example.unreadable")
        fake.failCalls("record(com.example.refused") { SecurityException("no") }

        val metrics = runStage()

        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_LOOKED_AFTER_KEY to 1), metrics.breakdownByKey)
        assertEquals(
            listOf(
                "com.example.unreadable (record) -> IllegalStateException: simulated failure",
                "com.example.refused (record) -> SecurityException: no",
            ),
            metrics.errorSamples,
        )
        assertEquals(3, metrics.expectedSkippedCount + metrics.failedCount)
    }

    @Test
    fun waitsForRecordsThatShowLaterAndRequestsThemOnlyOnce() {
        install(app("com.example.one", CAMERA), app("com.example.two", uid = 10_301))
        fake.grantedPermissions.add(Triple(0, "com.example.one", CAMERA))
        fake.refreshesUntilRecordsShow = 4

        val metrics = runStage()

        assertEquals(2, metrics.actionableCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("record(") })
    }

    @Test
    fun requestsAMissingRecordOnceMoreAfterAQuietPeriodAndThenSaysWhatIsMissing() {
        val lost = app("com.example.lost")
        val refused = app("com.example.refused", uid = 10_301)
        install(lost, refused)
        open(lost, 10008)
        open(refused, 10008)
        fake.recordsRefusedFor += listOf(lost.packageName, refused.packageName)
        fake.failCalls("record(com.example.lost") {
            // The first request gets lost with a permission manager that is restarted, the second one arrives.
            if (fake.mutatingCalls.count { it.startsWith("record(com.example.lost") } == 2) {
                fake.recordsRefusedFor.remove(lost.packageName)
            }
            null
        }

        val metrics = runStage(stages = GRANTING_STAGES_OFF)

        assertEquals(1, metrics.actionableCount)
        assertEquals(
            listOf(
                "com.example.refused (record) -> HyperOS did not record ACCESS_GALLERY, ACCESS_SOCIALITY, " +
                    "AUTO_START, READ_CLIPBOARD, WRITE_CLIPBOARD, AUDIO_MEDIA_VOLUME and may take that back",
            ),
            metrics.errorSamples,
        )
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("record(com.example.refused") })
        assertTrue("waited $clockMs ms", clockMs in 60_000L..61_000L)
    }

    @Test
    fun leavesOpenWhatIsOnItsWayWhenTheRunIsCancelled() {
        install(app("com.example.recorded"), app("com.example.pending", uid = 10_301))
        fake.recordsRefusedFor.add("com.example.pending")

        val metrics = runStage(cancellation = RunCancellation { fake.calls.any { it.startsWith("refresh(") } })

        assertEquals(1, metrics.actionableCount)
        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_CONFIRMED_KEY to 1), metrics.breakdownByKey)
        assertEquals(0, metrics.failedCount)
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("record(") })
        assertEquals(0L, clockMs)
    }

    @Test
    fun countsWhatItHasAskedForWhenSystemServerDies() {
        cameraApps(3)
        // The first app has been tried out by then, and the requests for the others are on their way.
        fake.failCalls("refresh(") {
            DeadObjectException().takeIf { fake.calls.any { it.startsWith("record(com.example.app3") } }
        }

        val abort = assertThrows(RunAbortedException::class.java) { runStage() }

        val metrics = checkNotNull(abort.partialStage).perUserMetrics.single()
        assertEquals(1, metrics.actionableCount)
        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_CONFIRMED_KEY to 2), metrics.breakdownByKey)
        assertEquals(0, metrics.failedCount)
    }

    @Test
    fun aCancelEndsTheRequestsButLeavesNoAppUnchecked() {
        val apps = cameraApps(4)
        val copy = apps.last().copy(userId = 999, uid = 99_910_304)
        fake.packagesByUser[999] = mutableListOf(copy)
        fake.restoreHyperOsDefaults(copy)
        // The question for the records started a permission manager, which works through all apps by itself.
        fake.failCalls("record(com.example.app2") {
            for (app in listOf(apps.last(), copy)) {
                takeAway(app, CAMERA)
                close(app, 10008)
            }
            null
        }

        val (main, dualApps) = execute(
            cancellation = RunCancellation { fake.calls.any { it.startsWith("record(com.example.app2") } },
        ).perUserMetrics

        assertEquals(2, main.actionableCount)
        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_REACHED_KEY to 2), main.breakdownByKey)
        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_REACHED_KEY to 1), dualApps.breakdownByKey)
        assertEquals(emptyList<String>(), main.errorSamples + dualApps.errorSamples)
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("record(") })
        assertTrue((apps + copy).all { app -> heldBy(app) == setOf(CAMERA) && isOpen(app, 10008) })
        assertEquals(0L, clockMs)
    }

    @Test
    fun keepsLookingAfterACancelWhileAppsAreLosingSomething() {
        val apps = cameraApps(3)
        // Two earlier states of each app are still to be carried out.
        val stillToLose = ArrayDeque(apps + apps)
        fun loseNext() {
            stillToLose.removeFirstOrNull()?.let { app -> takeAway(app, CAMERA) }
        }
        fake.failCalls("refresh(") {
            if (stillToLose.size == 2 * apps.size) loseNext()
            null
        }

        val metrics = runStage(cancellation = RunCancellation { true }, whileWaiting = ::loseNext)
        while (stillToLose.isNotEmpty()) loseNext()

        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_REACHED_KEY to 3), metrics.breakdownByKey)
        assertEquals(3, fake.grantedPermissions.size)
    }

    @Test
    fun keepsLookingWhileSeveralAppsAreLosingTheSameAgain() {
        val apps = cameraApps(3)
        // Between two looks HyperOS gets through an earlier state of every app.
        var statesLeft = 4
        fun carryOutNext() {
            if (statesLeft-- > 0) apps.forEach { app -> takeAway(app, CAMERA) }
        }
        fake.failCalls("refresh(") {
            if (statesLeft == 4) carryOutNext()
            null
        }

        runStage(cancellation = RunCancellation { true }, whileWaiting = ::carryOutNext)
        while (statesLeft > 0) carryOutNext()

        assertEquals(3, fake.grantedPermissions.size)
    }

    @Test
    fun doesNotKeepLookingBecauseOfWhatIsGoneAtEveryLook() {
        val apps = cameraApps(5)
        // An op that something closes whenever it is open, and permissions that cannot be given back.
        fake.failCalls("refresh(") {
            close(apps.first(), 10008)
            apps.drop(1).forEach { app -> takeAway(app, CAMERA) }
            fake.ungrantablePermissions.add(CAMERA)
            null
        }

        runStage(cancellation = RunCancellation { true })

        assertEquals(2, fake.calls.count { it.startsWith("refresh(") })
        assertTrue(isOpen(apps.first(), 10008))
    }

    @Test
    fun doesNotWaitLongForAPermissionLayerThatIsSwitchedOff() {
        install(app("com.example.one"), app("com.example.two", uid = 10_301))
        fake.permissionLayerSuspended = true
        fake.recordsRefusedFor += listOf("com.example.one", "com.example.two")

        val metrics = runStage()

        assertEquals(mapOf(HyperOsGrantRecordStage.PERMISSION_LAYER_SUSPENDED_KEY to 2), metrics.breakdownByKey)
        assertEquals(0, metrics.failedCount)
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("record(") })
        assertTrue("waited $clockMs ms", clockMs <= 1_200L)

        // A version that keeps the record all the same has done what was asked of it.
        fake.recordsRefusedFor.clear()
        assertEquals(2, runStage().actionableCount)
    }

    @Test
    fun anAuditAnnouncesNoRecordThatTheBuildWouldNotTake() {
        val recorded = app("com.example.recorded")
        install(recorded, app("com.example.new", uid = 10_301))
        runStage()
        fake.records.removeAll { (_, packageName) -> packageName != recorded.packageName }
        fake.permissionLayerSuspended = true
        assertEquals("builds for China take it all the same", 1, runStage(dryRun = true).actionableCount)

        fake.isInternational = true
        val audit = runStage(dryRun = true)

        assertEquals(mapOf(HyperOsGrantRecordStage.PERMISSION_LAYER_SUSPENDED_KEY to 1), audit.breakdownByKey)
        assertEquals(0, audit.actionableCount)
        assertEquals(1, audit.alreadyCleanCount)
    }

    @Test
    fun forgetsAPackageThatIsUninstalledWhileItsRecordIsOnItsWay() {
        install(app("com.example.gone"))
        fake.recordsRefusedFor.add("com.example.gone")
        fake.failCalls("refresh(") {
            fake.unknownToPermissionManager.add("com.example.gone")
            null
        }

        val metrics = runStage()

        assertEquals(mapOf(HyperOsGrantRecordStage.NOT_LOOKED_AFTER_KEY to 1), metrics.breakdownByKey)
        assertEquals(0, metrics.failedCount + metrics.actionableCount)
    }

    @Test
    fun doesNotTakeAnUninstalledAppForOneThatRecordingHasHarmed() {
        val apps = cameraApps(5)
        apps.forEach { app ->
            fake.failCalls("record(${app.packageName}") {
                takeAway(app, CAMERA)
                if (app in apps.take(2)) {
                    fake.recordsRefusedFor.add(app.packageName)
                    fake.packagesByUser.getValue(0).remove(app)
                }
                null
            }
        }

        val metrics = runStage()

        // The two after it are the ones that count.
        val expected = mapOf(
            HyperOsGrantRecordStage.NOT_LOOKED_AFTER_KEY to 2,
            HyperOsGrantRecordStage.RECORDING_STOPPED_KEY to 1,
        )
        assertEquals(expected, metrics.breakdownByKey)
        assertEquals(2, metrics.failedCount)
    }

    @Test
    fun stopsAtTheSecondAppThatLosesAGrantAndGivesTheGrantsBack() {
        cameraApps(5)

        val problems = stopAtTheSecondApp()

        assertEquals(List(2) { "allowed again after HyperOS took back CAMERA" }, problems)
    }

    @Test
    fun stopsAsWellWhenARecordThatCostsAGrantDoesNotEvenShow() {
        cameraApps(5).mapTo(fake.recordsRefusedFor) { it.packageName }

        val expected = "allowed again after HyperOS took back CAMERA; HyperOS did not record CAMERA, "
        assertTrue(stopAtTheSecondApp().all { it.startsWith(expected) })
    }

    /** Takes the camera from every app that is recorded and returns what the report says about the first two. */
    private fun stopAtTheSecondApp(): List<String> {
        fake.failCalls("record(") {
            fake.grantedPermissions.removeAll { (_, packageName) -> "record($packageName," in fake.calls.last() }
            null
        }

        val metrics = runStage()

        // Each of the two gets a second chance.
        assertEquals(4, fake.mutatingCalls.count { it.startsWith("record(") })
        assertEquals(mapOf(HyperOsGrantRecordStage.RECORDING_STOPPED_KEY to 3), metrics.breakdownByKey)
        assertEquals(5, fake.grantedPermissions.size)
        assertEquals(
            listOf("com.example.app1 (record)", "com.example.app2 (record)"),
            metrics.errorSamples.map { it.substringBefore(" -> ") },
        )
        return metrics.errorSamples.map { it.substringAfter(" -> ") }
    }

    @Test
    fun triesOutNoAppWhoseRecordShowsBeforeAnythingHasHappened() {
        val apps = cameraApps(5)
        apps.take(2).mapTo(fake.recordsWithoutSign) { it.packageName }
        // Whoever looks right after the first two requests finds everything in order.
        val recorded = HashSet<String>()
        fake.failCalls("record(") {
            recorded.add(fake.calls.last().substringAfter('(').substringBefore(','))
            if (!fake.recordsWithoutSign.containsAll(recorded)) {
                fake.grantedPermissions.removeAll { (_, packageName) -> packageName in recorded }
            }
            null
        }

        val metrics = runStage()

        assertEquals(mapOf(HyperOsGrantRecordStage.RECORDING_STOPPED_KEY to 1), metrics.breakdownByKey)
        assertEquals(4, metrics.failedCount)
        assertEquals(5, fake.grantedPermissions.size)
        // Nobody asks once more for what costs an app its permissions.
        assertEquals(1, fake.mutatingCalls.count { it.startsWith("record(com.example.app1") })
    }

    @Test
    fun goesOnRecordingWhenTheFirstAppsLoseNothingButAnOp() {
        val apps = cameraApps(4)
        apps.take(2).forEach { app ->
            fake.failCalls("record(${app.packageName}") {
                close(app, 10008)
                null
            }
        }

        val metrics = runStage()

        assertEquals(emptyMap<String, Int>(), metrics.breakdownByKey)
        assertEquals(2, metrics.actionableCount)
        assertEquals(2, metrics.failedCount)
        assertTrue(apps.all { app -> isOpen(app, 10008) })
    }

    @Test
    fun goesOnWhenOnlyOneAppLosesAGrantAndStillReportsAnyLaterLoss() {
        cameraApps(4)
        for (packageName in listOf("com.example.app1", "com.example.app4")) {
            fake.failCalls("record($packageName") {
                fake.grantedPermissions.remove(Triple(0, packageName, CAMERA))
                null
            }
        }

        val metrics = runStage()

        assertEquals(2, metrics.actionableCount)
        assertEquals(2, metrics.failedCount)
        assertFalse(HyperOsGrantRecordStage.RECORDING_STOPPED_KEY in metrics.breakdownByKey)
        assertEquals(4, fake.grantedPermissions.size)
    }

    @Test
    fun putsRightWhatAnEarlierIdeaOfTheFirstAppClosedAfterItsRecord() {
        val first = app("com.example.first", CONTACTS)
        val second = app("com.example.second", CONTACTS, uid = 10_301)
        install(first, second)
        listOf(first, second).forEach { app -> hold(app, CONTACTS) }
        // A permission manager that has just started still has its own idea of the first app in line. It closes the op
        // behind the permission as well, and that one does not return with the permission.
        var isDone = false
        fake.failCalls("record(com.example.second") {
            if (!isDone) {
                takeAway(first, CONTACTS)
                close(first, 4, 10008)
                close(second, 4)
                isDone = true
            }
            null
        }

        val metrics = runStage()

        assertEquals(2, metrics.actionableCount)
        assertEquals(emptyList<String>(), metrics.errorSamples)
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("record(com.example.first") })
        assertEquals(setOf(CONTACTS), heldBy(first))
        assertTrue(isOpen(first, 4) && isOpen(first, 10008) && isOpen(second, 4))
    }

    @Test
    fun looksAgainForAsLongAsAppsAreLosingSomething() {
        val apps = cameraApps(4)
        runStage()
        assertEquals(4, runStage().alreadyCleanCount)
        val stillToLose = ArrayDeque(apps)
        fun loseNext() {
            stillToLose.removeFirstOrNull()?.let { app -> takeAway(app, CAMERA) }
        }
        // What a permission manager has decided at its start, before it had read its own records, is carried out later
        // and for one app after the other.
        fake.failCalls("findMissing(com.example.app4") {
            if (stillToLose.size == 4) loseNext()
            null
        }

        val metrics = runStage(whileWaiting = ::loseNext)
        while (stillToLose.isNotEmpty()) loseNext()

        assertEquals(4, metrics.actionableCount)
        assertEquals(emptyList<String>(), metrics.errorSamples)
        assertEquals(4, fake.grantedPermissions.size)

        // The same goes for apps that cannot be recorded, because the permission manager is still busy.
        fake.failCalls("availability(")
        fake.failCalls("refresh(") {
            if (stillToLose.isEmpty() && clockMs == 0L) {
                stillToLose.addAll(apps)
                loseNext()
            }
            null
        }
        val unanswered = runStage(whileWaiting = ::loseNext)
        while (stillToLose.isNotEmpty()) loseNext()

        assertEquals(mapOf(HyperOsGrantRecordStage.NO_ANSWER_KEY to 4), unanswered.breakdownByKey)
        assertEquals(4, fake.grantedPermissions.size)
    }

    @Test
    fun givesARecordWithoutASignTimeToBeCarriedOutBeforeItLooks() {
        val app = cameraApps(1).single()
        fake.recordsWithoutSign.add(app.packageName)
        var isToBeCarriedOut = false
        fun carryOut() {
            if (isToBeCarriedOut) takeAway(app, CAMERA)
            isToBeCarriedOut = false
        }
        fake.failCalls("record(") {
            isToBeCarriedOut = true
            null
        }

        val metrics = runStage(whileWaiting = ::carryOut)
        carryOut()

        assertEquals(setOf(CAMERA), heldBy(app))
        assertEquals(1, metrics.failedCount)
    }

    @Test
    fun givesBackNoMoreThanAnAppHadWhereNoStageOpensMore() {
        val limited = app("com.example.limited", CONTACTS, APP_LIST)
        val free = app("com.example.free", CONTACTS, APP_LIST, uid = 10_301)
        install(limited, free)
        open(free, 4, 10022)
        close(limited, 4, 10022)
        for (app in listOf(limited, free)) {
            hold(app, CONTACTS)
            hold(app, APP_LIST)
        }
        var isDone = false
        fake.failCalls("record(com.example.free") {
            if (!isDone) {
                for (app in listOf(limited, free)) {
                    takeAway(app, CONTACTS)
                    takeAway(app, APP_LIST)
                    close(app, 4, 10022)
                }
            }
            isDone = true
            null
        }

        runStage(stages = GRANTING_STAGES_OFF)

        for (app in listOf(limited, free)) {
            assertEquals(setOf(CONTACTS, APP_LIST), heldBy(app))
            assertEquals(app.packageName, app == free, isOpen(app, 4))
            assertEquals(app.packageName, app == free, isOpen(app, 10022))
        }
    }

    @Test
    fun givesBackWhatItGetsNoAnswerAbout() {
        val app = cameraApps(1).single()
        var isBusy = false
        fake.failCalls("availability(")
        fake.failCalls("refresh(") {
            takeAway(app, CAMERA)
            isBusy = true
            null
        }
        fake.failCalls("checkPermission($CAMERA") {
            if (isBusy) IllegalStateException("busy").also { isBusy = false } else null
        }

        val metrics = runStage()

        assertFalse(isBusy)
        assertEquals(setOf(CAMERA), heldBy(app))
        assertEquals(mapOf(HyperOsGrantRecordStage.NO_ANSWER_KEY to 1), metrics.breakdownByKey)
    }

    @Test
    fun recordsAgainWhatAPermissionManagerForgotThatDiedAfterItHadConfirmedIt() {
        val apps = cameraApps(3)
        val lastRecord = "record(${apps.last().packageName}"
        var hasDied = false
        fake.failCalls("findMissing(${apps.last().packageName}") {
            if (!hasDied && fake.mutatingCalls.any { it.startsWith(lastRecord) }) {
                hasDied = true
                fake.records.clear()
            }
            null
        }

        val metrics = runStage()

        assertTrue(hasDied)
        assertEquals(3, metrics.actionableCount)
        assertTrue(apps.all { app -> 12 in numbersOf(app) })
    }

    @Test
    fun namesWhatAnAppLostForGoodBeforeAnythingElse() {
        val apps = cameraApps(12)
        val harmed = apps.last()
        fake.failCalls("record(${harmed.packageName}") {
            takeAway(harmed, CAMERA)
            fake.ungrantablePermissions.add(CAMERA)
            null
        }

        val metrics = runStage()

        val expected = "com.example.app12 (record) -> HyperOS took back CAMERA, which could not be allowed again"
        assertEquals(listOf(expected), metrics.errorSamples)
        assertTrue("waited $clockMs ms", clockMs < 10_000L)

        // A report has room for ten descriptions.
        fake.records.clear()
        hold(harmed, CAMERA)
        apps.mapTo(fake.recordsRefusedFor) { it.packageName }
        val refused = runStage()

        assertEquals(12, refused.failedCount)
        assertTrue(refused.errorSamples.first(), refused.errorSamples.first().startsWith(expected))
    }

    @Test
    fun reportsAnOpThatRecordingKeepsClosing() {
        val app = app("com.example.plain")
        install(app)
        fake.failCalls("record(") {
            close(app, 10008)
            null
        }

        val metrics = runStage()

        assertEquals(
            listOf("com.example.plain (record) -> allowed again after HyperOS took back AUTO_START"),
            metrics.errorSamples,
        )
        assertEquals(0, metrics.actionableCount)
        assertTrue(isOpen(app, 10008))
    }

    private fun install(vararg apps: InstalledAppDescriptor) {
        fake.packagesByUser[0] = apps.toMutableList()
        fake.becomeHyperOs(*apps)
    }

    /** Installs apps that hold the camera permission and have something to lose with it. */
    private fun cameraApps(count: Int): List<InstalledAppDescriptor> {
        val apps = (1..count).map { index -> app("com.example.app$index", CAMERA, uid = 10_300 + index) }
        install(*apps.toTypedArray())
        apps.forEach { app -> hold(app, CAMERA) }
        return apps
    }

    private fun hold(app: InstalledAppDescriptor, permission: String) {
        fake.grantedPermissions.add(Triple(app.userId, app.packageName, permission))
    }

    private fun takeAway(app: InstalledAppDescriptor, permission: String) {
        fake.grantedPermissions.remove(Triple(app.userId, app.packageName, permission))
    }

    private fun heldBy(app: InstalledAppDescriptor): Set<String> = app.requestedPermissions
        .filterTo(HashSet()) { Triple(app.userId, app.packageName, it) in fake.grantedPermissions }

    private fun open(app: InstalledAppDescriptor, vararg opCodes: Int) =
        setModes(app, opCodes, PermissionFlagConstants.MODE_ALLOWED)

    private fun close(app: InstalledAppDescriptor, vararg opCodes: Int) =
        setModes(app, opCodes, PermissionFlagConstants.MODE_IGNORED)

    private fun setModes(app: InstalledAppDescriptor, opCodes: IntArray, mode: Int) {
        for (opCode in opCodes) fake.pkgOpModes[Triple(opCode, app.uid, app.packageName)] = mode
    }

    private fun isOpen(app: InstalledAppDescriptor, opCode: Int): Boolean =
        fake.checkOperationRaw(opCode, app.uid, app.packageName) == PermissionFlagConstants.MODE_ALLOWED

    private fun numbersOf(app: InstalledAppDescriptor): Set<Int> = fake.records
        .filter { (userId, packageName) -> userId == app.userId && packageName == app.packageName }
        .mapTo(HashSet()) { it.third }

    private fun runStage(
        dryRun: Boolean = false,
        stages: StageToggleConfig = StageToggleConfig(),
        partlyScopedUids: Set<Int> = emptySet(),
        cancellation: RunCancellation = RunCancellation(),
        whileWaiting: () -> Unit = {},
    ): StageUserMetrics =
        execute(dryRun, stages, partlyScopedUids, cancellation, whileWaiting).perUserMetrics.single()

    private fun execute(
        dryRun: Boolean = false,
        stages: StageToggleConfig = StageToggleConfig(),
        partlyScopedUids: Set<Int> = emptySet(),
        cancellation: RunCancellation = RunCancellation(),
        whileWaiting: () -> Unit = {},
    ): StageExecutionResult {
        clockMs = 0L
        val pause = { ms: Long ->
            clockMs += ms
            whileWaiting()
        }
        val context = fake.stageContext(
            config = RunConfiguration(stages = stages, dryRun = dryRun),
            // The run works with the packages it found at its start.
            packagesByUser = fake.packagesByUser.mapValues { (_, packages) -> packages.toList() },
            partlyScopedUids = partlyScopedUids,
            cancellation = cancellation,
            nowMs = { clockMs },
        )
        return HyperOsGrantRecordStage(fake, fake, fake, fake, fake, pause).execute(context) { _, _, _ -> }
    }

    private fun app(packageName: String, vararg permissions: String, uid: Int = 10_300) = InstalledAppDescriptor(
        packageName = packageName,
        userId = 0,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = 36,
        requestedPermissions = permissions.toList(),
        hasDedicatedUid = true,
    )

    private companion object {
        const val CAMERA = "android.permission.CAMERA"
        const val CONTACTS = "android.permission.READ_CONTACTS"
        const val NOTIFY = "android.permission.POST_NOTIFICATIONS"
        const val OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW"
        const val APP_LIST = "com.android.permission.GET_INSTALLED_APPS"
        const val FULL_SCREEN = "android.permission.USE_FULL_SCREEN_INTENT"

        /** Leaves everything as the test arranged it, because no stage of the run is meant to allow more. */
        val GRANTING_STAGES_OFF = StageToggleConfig(
            runtimePermissions = false,
            appOps = false,
            notifications = false,
            hyperOsPermissions = false,
            hyperOsAutostart = false,
        )

        fun op(opCode: Int, name: String, permission: String? = null) = AppOpDescriptor(
            opCode = opCode,
            opName = name,
            publicName = "android:${name.lowercase()}",
            permission = permission,
            defaultMode = PermissionFlagConstants.MODE_ALLOWED,
            switchOp = opCode,
            isCanonicalForPermission = permission != null,
        )
    }
}
