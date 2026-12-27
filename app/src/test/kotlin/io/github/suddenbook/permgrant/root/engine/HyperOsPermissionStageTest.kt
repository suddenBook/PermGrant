package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the switches HyperOS adds to Android's permissions: which of them are opened for a package, which are left
 * alone and why, and what else it takes until an app notices.
 */
class HyperOsPermissionStageTest {
    private val fake = FakeDeviceGateways().apply {
        appOpsCatalog = appOpsCatalog + listOf(
            op(READ_CONTACTS_OP, "READ_CONTACTS", READ_CONTACTS),
            op(READ_CALL_LOG_OP, "READ_CALL_LOG", READ_CALL_LOG),
            op(READ_CLIPBOARD_OP, "READ_CLIPBOARD", permission = null),
            op(WRITE_CLIPBOARD_OP, "WRITE_CLIPBOARD", permission = null),
            op(MEDIA_VOLUME_OP, "AUDIO_MEDIA_VOLUME", permission = null),
        )
        dangerousPermissions += listOf(READ_CONTACTS, READ_CALL_LOG)
        separatelyLimitedOps += listOf(READ_CONTACTS_OP, READ_CALL_LOG_OP)
    }

    @Test
    fun allowsWhatConcernsAPackageAndFindsNothingLeftToDoAfterwards() {
        val app = app("com.example.chat", "android.permission.BLUETOOTH_CONNECT", targetSdk = 32)
        install(app)

        val audit = runStage(dryRun = true)
        assertEquals(
            mapOf(
                "BACKGROUND_START_ACTIVITY" to 1,
                "SHOW_WHEN_LOCKED" to 1,
                "INSTALL_SHORTCUT" to 1,
                "GET_INSTALLED_APPS" to 1,
                "SHAKE" to 1,
                "LIVE_WALL_PAPER" to 1,
                "BLUETOOTH_CHANGE" to 1,
            ),
            audit.breakdownByKey,
        )
        assertEquals(emptyList<String>(), fake.mutatingCalls)

        val grant = runStage(dryRun = false)
        assertEquals(audit.breakdownByKey, grant.breakdownByKey)
        assertEquals(emptyList<String>(), grant.errorSamples)
        for (opCode in listOf(10021, 10020, 10017, 10022, 10044, 10045, 10002)) {
            assertEquals("$opCode", PermissionFlagConstants.MODE_ALLOWED, modeOf(opCode, app))
        }
        // Wi-Fi switching stays off, because the app never asked for the permission behind it.
        assertEquals(PermissionFlagConstants.MODE_IGNORED, modeOf(10001, app))

        fake.mutatingCalls.clear()
        assertEquals(0, runStage(dryRun = false).actionableCount)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun treatsAskingEveryTimeAsNotAllowed() {
        val app = app("com.example.wifi", "android.permission.CHANGE_WIFI_STATE", targetSdk = 28)
        install(app)
        fake.pkgOpModes[Triple(10001, app.uid, app.packageName)] = MODE_ASK

        assertEquals(1, runStage(dryRun = false).breakdownByKey["WIFI_CHANGE"])
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(10001, app))
    }

    @Test
    fun leavesASwitchAloneThatTheAppDeclinesInItsManifest() {
        val app = app("com.example.modest")
        install(app)
        fake.manifestFlags[app.packageName] = setOf("do_not_need_get_installed_apps", "unrelated_flag")

        val metrics = runStage(dryRun = false)

        assertEquals(1, metrics.breakdownByKey[HyperOsPermissionStage.DECLINED_BY_APP_KEY])
        assertNull(metrics.breakdownByKey["GET_INSTALLED_APPS"])
        assertEquals(PermissionFlagConstants.MODE_IGNORED, modeOf(10022, app))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(10044, app))
        assertEquals(0, metrics.failedCount)
    }

    @Test
    fun opensNothingAnAppMayHaveDeclinedWhenItsManifestCannotBeRead() {
        val app = app("com.example.unreadable")
        install(app)
        fake.failCalls("readManifestFlags(")

        val metrics = runStage(dryRun = false)

        assertEquals(1, metrics.failedCount)
        for (opCode in listOf(10022, 10044, 10045)) {
            assertEquals("$opCode", PermissionFlagConstants.MODE_IGNORED, modeOf(opCode, app))
        }
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(10021, app))
    }

    @Test
    fun leavesASwitchToTheStageThatOpensItAlongWithAPermission() {
        val asking = app("com.example.launcher", APP_LIST_PERMISSION)
        val other = app("com.example.chat", uid = 10_301)
        install(asking, other)
        fun appsReported(
            stages: StageToggleConfig = StageToggleConfig(),
            enforcingOps: Map<String, HyperOsSwitch> = HyperOsRuntimePermissions.ENFORCING_OPS,
        ) = execute(dryRun = true, stages, enforcingOps).single().breakdownByKey["GET_INSTALLED_APPS"]

        assertEquals("a build without the permission", 2, appsReported())
        fake.dangerousPermissions += APP_LIST_PERMISSION
        assertEquals("only the app that does not ask for it", 1, appsReported())
        assertEquals("that stage is off", 2, appsReported(StageToggleConfig(runtimePermissions = false)))
        assertEquals("that stage opens no op here", 2, appsReported(enforcingOps = emptyMap()))
        val fixed = Triple(0, asking.packageName, APP_LIST_PERMISSION)
        fake.permissionFlags[fixed] = PermissionFlagConstants.FLAG_PERMISSION_SYSTEM_FIXED
        fake.grantedPermissions.add(fixed)
        assertEquals("that stage leaves a fixed permission alone, and the op with it", 2, appsReported())
    }

    @Test
    fun keepsTheOpOfAPermissionClosedThatIsFixedAsDenied() {
        val app = app("com.example.managed", APP_LIST_PERMISSION)
        install(app)
        fake.dangerousPermissions += APP_LIST_PERMISSION
        fake.permissionFlags[Triple(0, app.packageName, APP_LIST_PERMISSION)] =
            PermissionFlagConstants.FLAG_PERMISSION_POLICY_FIXED
        fun denialsCounted(stages: StageToggleConfig): Int? =
            runStage(dryRun = false, stages).breakdownByKey[RuntimePermissionStage.POLICY_FIXED_KEY]

        assertNull("the stage for runtime permissions counts it", denialsCounted(StageToggleConfig()))
        assertEquals(1, denialsCounted(StageToggleConfig(runtimePermissions = false)))
        assertEquals(PermissionFlagConstants.MODE_IGNORED, modeOf(10022, app))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(10044, app))
    }

    @Test
    fun opensTheSensitiveSwitchesOnlyWhileTheirOwnToggleIsOn() {
        val app = app("com.example.sms", "android.permission.READ_SMS", "android.permission.INTERNET")
        install(app)
        fake.pkgOpModes[Triple(GET_OAID_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        val sensitive = setOf("READ_NOTIFICATION_SMS", "SEND_MMS", "GET_OAID")
        fun reported(isOn: Boolean) = runStage(
            dryRun = true,
            stages = StageToggleConfig(includeSensitiveHyperOsSwitches = isOn),
        ).breakdownByKey.keys

        assertTrue(reported(isOn = true).containsAll(sensitive))
        assertEquals(emptySet<String>(), reported(isOn = false) intersect sensitive)
    }

    @Test
    fun liftsALimitUnderAGrantedPermissionAndLeavesAMissingPermissionToItsOwnStage() {
        val limited = app("com.example.limited", READ_CONTACTS)
        val denied = app("com.example.denied", READ_CONTACTS, uid = 10_301)
        install(limited, denied)
        fake.grantedPermissions.add(Triple(0, limited.packageName, READ_CONTACTS))
        fake.pkgOpModes[Triple(READ_CONTACTS_OP, limited.uid, limited.packageName)] =
            PermissionFlagConstants.MODE_FOREGROUND

        assertEquals(1, runStage(dryRun = true).breakdownByKey["READ_CONTACTS"])
        val grant = runStage(dryRun = false)

        assertEquals(1, grant.breakdownByKey["READ_CONTACTS"])
        assertEquals(0, grant.failedCount)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(READ_CONTACTS_OP, limited))
        assertTrue(fake.setModeCalls.none { it.first == READ_CONTACTS_OP && it.second == denied.packageName })
    }

    @Test
    fun skipsAnOpThatARestrictionOfTheUserClosesInsteadOfReportingAFailureForEveryApp() {
        // Additional users may not call by default, and guests may not either.
        val app = app("com.example.dialer", READ_CALL_LOG, uid = 1_010_300, userId = 10)
        install(app)
        fake.grantedPermissions.add(Triple(10, app.packageName, READ_CALL_LOG))
        fake.restrictedOps += Pair(READ_CALL_LOG_OP, app.uid)
        val restricted = mapOf(HyperOsPermissionStage.USER_RESTRICTION_KEY to 1)
        fun callLogKeys(metrics: StageUserMetrics) = metrics.breakdownByKey
            .filterKeys { it == "READ_CALL_LOG" || it == HyperOsPermissionStage.USER_RESTRICTION_KEY }

        assertEquals(restricted, callLogKeys(runStage(dryRun = true)))
        val grant = runStage(dryRun = false)
        assertEquals(restricted, callLogKeys(grant))
        assertEquals(0, grant.failedCount)
        assertTrue(fake.setModeCalls.none { it.first == READ_CALL_LOG_OP })

        // A mode the platform still lists for the uid but does not heed any more explains nothing.
        fake.uidOpModes[Pair(READ_CALL_LOG_OP, app.uid)] = PermissionFlagConstants.MODE_FOREGROUND
        assertEquals(restricted, callLogKeys(runStage(dryRun = true)))
        fake.uidOpModes.clear()

        // The limit HyperOS puts on every app at first hides the restriction until it is lifted.
        fake.pkgOpModes[Triple(READ_CALL_LOG_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        val lifting = runStage(dryRun = false)
        assertEquals(restricted, callLogKeys(lifting))
        assertEquals(0, lifting.failedCount)
        assertEquals(
            PermissionFlagConstants.MODE_ALLOWED,
            fake.pkgOpModes[Triple(READ_CALL_LOG_OP, app.uid, app.packageName)],
        )
    }

    @Test
    fun skipsALimitThatHoldsForASharedUidAndLiftsOneOfAPackageThere() {
        val held = app("com.example.held", READ_CONTACTS).copy(hasDedicatedUid = false)
        val free = app("com.example.free", READ_CONTACTS, uid = 10_301).copy(hasDedicatedUid = false)
        install(held, free)
        for (app in listOf(held, free)) {
            fake.grantedPermissions.add(Triple(0, app.packageName, READ_CONTACTS))
            fake.pkgOpModes[Triple(READ_CONTACTS_OP, app.uid, app.packageName)] =
                PermissionFlagConstants.MODE_FOREGROUND
        }
        fake.uidOpModes[Pair(READ_CONTACTS_OP, held.uid)] = PermissionFlagConstants.MODE_FOREGROUND

        for (dryRun in listOf(true, false)) {
            val metrics = runStage(dryRun)
            assertEquals(1, metrics.breakdownByKey[HyperOsPermissionStage.SHARED_UID_KEY])
            assertEquals(1, metrics.breakdownByKey["READ_CONTACTS"])
            assertEquals(emptyList<String>(), metrics.errorSamples)
        }
        assertEquals(
            listOf("setMode($READ_CONTACTS_OP, ${free.uid}, ${free.packageName}, 0)"),
            fake.mutatingCalls.filter { it.startsWith("setMode($READ_CONTACTS_OP,") },
        )
    }

    @Test
    fun reportsALimitThatStaysAlthoughNoRestrictionIsBehindIt() {
        val app = app("com.example.stuck", READ_CONTACTS)
        install(app)
        fake.grantedPermissions.add(Triple(0, app.packageName, READ_CONTACTS))
        // A platform that refuses to store a mode for the op, while an older version has left one behind.
        fake.separatelyLimitedOps -= READ_CONTACTS_OP
        fake.pkgOpModes[Triple(READ_CONTACTS_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

        val metrics = runStage(dryRun = false)

        assertEquals(1, metrics.failedCount)
        assertNull(metrics.breakdownByKey[HyperOsPermissionStage.USER_RESTRICTION_KEY])
    }

    @Test
    fun replacesTheEmptyDataHyperOsHandsOutBehindAGrantedPermission() {
        val app = app("com.example.crm", READ_CONTACTS)
        install(app)
        fake.pkgOpModes[Triple(READ_CONTACTS_REAL_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

        assertEquals(1, runStage(dryRun = false).breakdownByKey["READ_CONTACTS_REAL"])
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(READ_CONTACTS_REAL_OP, app))
    }

    @Test
    fun tellsTheMediaStorageOnceWhenItHasOpenedHiddenFolders() {
        val shutOut = app("com.example.gallery")
        val neverShutOut = app("com.example.notes", uid = 10_301)
        val secondCopy = shutOut.copy(userId = 999, uid = 99_910_300)
        val inOtherUser = shutOut.copy(userId = 10, uid = 1_010_300)
        fake.packagesByUser[0] = mutableListOf(shutOut, neverShutOut)
        fake.packagesByUser[999] = mutableListOf(secondCopy)
        fake.packagesByUser[10] = mutableListOf(inOtherUser)
        fake.becomeHyperOs(shutOut, neverShutOut, secondCopy, inOtherUser)
        for (app in listOf(shutOut, secondCopy, inOtherUser)) {
            fake.pkgOpModes[Triple(CAMERA_FOLDER_OP, app.uid, app.packageName)] = MODE_ASK
            fake.pkgOpModes[Triple(CHAT_FOLDERS_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        }

        execute(dryRun = true)
        assertEquals(emptyList<String>(), fake.mutatingCalls)

        val grant = execute(dryRun = false)
        assertEquals(listOf(1, 1, 1), grant.map { it.breakdownByKey["ACCESS_GALLERY"] })
        assertEquals(listOf(1, 1, 1), grant.map { it.breakdownByKey["ACCESS_SOCIALITY"] })
        // Each media storage hears of its own user's apps. The one behind the second copies remembers none of them.
        assertEquals(
            listOf("refreshHiddenFolders(com.example.gallery, 0)", "refreshHiddenFolders(com.example.gallery, 10)"),
            fake.mutatingCalls.filter { it.startsWith("refreshHiddenFolders(") },
        )
        // Told any earlier, it could look at an op that is still closed and remember that.
        val notice = fake.mutatingCalls.indexOf("refreshHiddenFolders(com.example.gallery, 0)")
        val lastWrite = fake.mutatingCalls.indexOfLast { it.startsWith("setMode(1003") && it.contains(", 10300, ") }
        assertTrue("written at $lastWrite, told at $notice", lastWrite in 0 until notice)

        // Once the folders are open there is nothing left to tell.
        fake.mutatingCalls.clear()
        execute(dryRun = false)
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun saysThatAnAppNoticesOpenedFoldersOnlyAfterARestartWhenTheMediaStorageDoesNotAnswer() {
        val app = app("com.example.gallery")
        install(app)
        fake.pkgOpModes[Triple(CAMERA_FOLDER_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        fake.failCalls("refreshHiddenFolders(")

        val metrics = runStage(dryRun = false)

        assertEquals(1, metrics.breakdownByKey["ACCESS_GALLERY"])
        assertEquals(1, metrics.breakdownByKey[HyperOsPermissionStage.FOLDERS_OPEN_AFTER_RESTART_KEY])
        assertEquals(0, metrics.failedCount)
    }

    @Test
    fun widensClipboardAndVolumeForAnAppThatHasItsUidToItself() {
        val alone = app("com.example.alone")
        val shared = app("com.example.shared", uid = 10_302).copy(hasDedicatedUid = false)
        install(alone, shared)
        for (app in listOf(alone, shared)) {
            fake.uidOpModes[Pair(WRITE_CLIPBOARD_OP, app.uid)] = PermissionFlagConstants.MODE_FOREGROUND
        }

        val metrics = runStage(dryRun = false)

        assertEquals(1, metrics.breakdownByKey["WRITE_CLIPBOARD"])
        assertEquals(1, metrics.breakdownByKey[HyperOsPermissionStage.SHARED_UID_KEY])
        assertEquals(0, metrics.failedCount)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(WRITE_CLIPBOARD_OP, alone))
        assertEquals(PermissionFlagConstants.MODE_FOREGROUND, modeOf(WRITE_CLIPBOARD_OP, shared))
        // The media volume was not narrowed, so it is not counted.
        assertNull(metrics.breakdownByKey["AUDIO_MEDIA_VOLUME"])
    }

    @Test
    fun isContentWhenAnAppReadsTheClipboardWhileOpenAndRaisesAnythingLess() {
        val whileOpen = app("com.example.usual")
        val asked = app("com.example.asked", uid = 10_301)
        install(whileOpen, asked)
        // HyperOS gives every app this much and takes back whatever goes beyond it.
        fake.uidOpModes[Pair(READ_CLIPBOARD_OP, whileOpen.uid)] = PermissionFlagConstants.MODE_FOREGROUND
        fake.uidOpModes[Pair(READ_CLIPBOARD_OP, asked.uid)] = MODE_ASK

        assertEquals(1, runStage(dryRun = false).breakdownByKey["READ_CLIPBOARD"])

        assertEquals(PermissionFlagConstants.MODE_FOREGROUND, modeOf(READ_CLIPBOARD_OP, whileOpen))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, modeOf(READ_CLIPBOARD_OP, asked))
    }

    @Test
    fun touchesNeitherCoreUidsNorPersistentProcessesNorOpsTheBuildDoesNotKnow() {
        val core = app("com.miui.securitycenter").copy(uid = 1000, isSystemApp = true)
        val persistent = app("com.android.systemui", uid = 10_303).copy(isSystemApp = true, isPersistent = true)
        val app = app("com.example.chat")
        install(core, persistent, app)
        // The live wallpaper switch does not exist before HyperOS 1.
        fake.vendorOps.remove(10045)

        val metrics = runStage(dryRun = false)

        assertEquals(2, metrics.expectedSkippedCount)
        assertTrue(fake.calls.none { it.contains("com.miui.securitycenter") || it.contains("systemui") })
        assertTrue(fake.calls.none { it.startsWith("checkOperationRaw(10045") || it.startsWith("setMode(10045") })
    }

    @Test
    fun saysSoWhenABuildDoesNotRevealTheOpsOfHyperOs() {
        install(app("com.example.chat"))
        fake.vendorOps.clear()

        val metrics = runStage(dryRun = true)

        assertEquals(mapOf(HyperOsPermissionStage.OPS_UNKNOWN_KEY to 1), metrics.breakdownByKey)
    }

    private fun install(vararg apps: InstalledAppDescriptor) {
        for ((userId, ofUser) in apps.groupBy { it.userId }) fake.packagesByUser[userId] = ofUser.toMutableList()
        fake.becomeHyperOs(*apps)
    }

    private fun modeOf(opCode: Int, app: InstalledAppDescriptor): Int =
        fake.checkOperationRaw(opCode, app.uid, app.packageName)

    private fun runStage(dryRun: Boolean, stages: StageToggleConfig = StageToggleConfig()): StageUserMetrics =
        execute(dryRun, stages).single()

    private fun execute(
        dryRun: Boolean,
        stages: StageToggleConfig = StageToggleConfig(),
        enforcingOps: Map<String, HyperOsSwitch> = HyperOsRuntimePermissions.ENFORCING_OPS,
    ): List<StageUserMetrics> =
        HyperOsPermissionStage(fake, fake, fake, fake, enforcingOps)
            .execute(fake.stageContext(RunConfiguration(stages = stages, dryRun = dryRun))) { _, _, _ -> }
            .perUserMetrics

    private fun app(
        packageName: String,
        vararg permissions: String,
        uid: Int = 10_300,
        userId: Int = 0,
        targetSdk: Int = 36,
    ) = InstalledAppDescriptor(
        packageName = packageName,
        userId = userId,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = targetSdk,
        requestedPermissions = permissions.toList(),
        hasDedicatedUid = true,
    )

    private companion object {
        const val APP_LIST_PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
        const val READ_CONTACTS = "android.permission.READ_CONTACTS"
        const val READ_CALL_LOG = "android.permission.READ_CALL_LOG"
        const val READ_CONTACTS_OP = 4
        const val READ_CALL_LOG_OP = 6
        const val READ_CLIPBOARD_OP = 29
        const val WRITE_CLIPBOARD_OP = 30
        const val MEDIA_VOLUME_OP = 36
        const val READ_CONTACTS_REAL_OP = 10029
        const val CAMERA_FOLDER_OP = 10034
        const val CHAT_FOLDERS_OP = 10035
        const val GET_OAID_OP = 10037

        /** HyperOS's own mode for a switch that asks each time. */
        const val MODE_ASK = 5

        fun op(opCode: Int, name: String, permission: String?) = AppOpDescriptor(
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
