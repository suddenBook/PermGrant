package io.github.suddenbook.permgrant.root.engine

import android.os.DeadObjectException
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.engine.AppOpModeEnforcer.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the write sequence of the AppOps enforcer: ALLOWED is the only mode it writes on the way to ALLOWED,
 * every write is read back, and ops that follow a runtime permission are never written.
 */
class AppOpModeEnforcerTest {
    private val fake = FakeDeviceGateways()
    private val sharedUidApp = app("com.example.shared", uid = 10_500, hasDedicatedUid = false)
    private val dedicatedUidApp = app("com.example.dedicated", uid = 10_501, hasDedicatedUid = true)

    @Test
    fun reportsAnAllowedOpWithoutWriting() {
        fake.pkgOpModes[Triple(ALL_FILES_OP, sharedUidApp.uid, sharedUidApp.packageName)] =
            PermissionFlagConstants.MODE_ALLOWED

        val outcome = enforcer().ensureAllowed(ALL_FILES_OP, sharedUidApp)

        assertEquals(Status.ALREADY_ALLOWED, outcome.status)
        assertEquals(listOf("checkOperationRaw(92, 10500, com.example.shared)"), fake.calls)
    }

    @Test
    fun reportsWhatAnAuditWouldGrantWithoutWriting() {
        val outcome = enforcer(dryRun = true).ensureAllowed(ALL_FILES_OP, dedicatedUidApp)

        assertEquals(Status.WOULD_GRANT, outcome.status)
        assertEquals(PermissionFlagConstants.MODE_DEFAULT, outcome.lastMode)
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun grantsAtPackageLevelAndStopsWhenTheReadBackShowsAllowed() {
        val outcome = enforcer().ensureAllowed(ALL_FILES_OP, dedicatedUidApp)

        assertEquals(Status.GRANTED, outcome.status)
        assertFalse(outcome.uidConflictFixed)
        assertEquals(
            listOf(
                "checkOperationRaw(92, 10501, com.example.dedicated)",
                "setMode(92, 10501, com.example.dedicated, 0)",
                "checkOperationRaw(92, 10501, com.example.dedicated)",
            ),
            fake.calls,
        )
    }

    @Test
    fun overridesABlockingUidModeOnlyOnADedicatedUid() {
        fake.uidOpModes[Pair(ALL_FILES_OP, dedicatedUidApp.uid)] = PermissionFlagConstants.MODE_IGNORED
        fake.uidOpModes[Pair(ALL_FILES_OP, sharedUidApp.uid)] = PermissionFlagConstants.MODE_IGNORED
        val enforcer = enforcer()

        val dedicated = enforcer.ensureAllowed(ALL_FILES_OP, dedicatedUidApp)
        assertEquals(Status.GRANTED, dedicated.status)
        assertTrue(dedicated.uidConflictFixed)
        assertEquals(
            listOf("setMode(92, 10501, com.example.dedicated, 0)", "setUidMode(92, 10501, 0)"),
            fake.mutatingCalls,
        )

        fake.mutatingCalls.clear()
        val shared = enforcer.ensureAllowed(ALL_FILES_OP, sharedUidApp)
        assertEquals(Status.FAILED, shared.status)
        assertEquals(PermissionFlagConstants.MODE_IGNORED, shared.lastMode)
        assertTrue(shared.errorMessage.orEmpty().contains("mode stayed at 1"))
        assertTrue(shared.errorMessage.orEmpty().contains("uid is shared"))
        assertEquals(listOf("setMode(92, 10500, com.example.shared, 0)"), fake.mutatingCalls)
    }

    @Test
    fun givesUpAfterBothWritesWhenARestrictionKeepsForcingTheMode() {
        fake.restrictedUids.add(dedicatedUidApp.uid)

        val outcome = enforcer().ensureAllowed(ALL_FILES_OP, dedicatedUidApp)

        assertEquals(Status.FAILED, outcome.status)
        assertEquals(
            "mode stayed at 1 after writing ALLOWED; a user restriction or suspension may be forcing it",
            outcome.errorMessage,
        )
        assertEquals(
            listOf("setMode(92, 10501, com.example.dedicated, 0)", "setUidMode(92, 10501, 0)"),
            fake.mutatingCalls,
        )
    }

    @Test
    fun writesNothingButAllowedWhateverStateItStartsFrom() {
        val startingModes = listOf(
            PermissionFlagConstants.MODE_IGNORED,
            PermissionFlagConstants.MODE_ERRORED,
            PermissionFlagConstants.MODE_DEFAULT,
            PermissionFlagConstants.MODE_FOREGROUND,
        )
        val enforcer = enforcer()
        for (uidMode in startingModes + listOf(null)) {
            for (packageMode in startingModes + listOf(null)) {
                for (target in listOf(sharedUidApp, dedicatedUidApp)) {
                    for (opCode in listOf(ALL_FILES_OP, RUN_IN_BACKGROUND_OP, SENSITIVE_NOTIFICATIONS_OP)) {
                        fake.uidOpModes.remove(Pair(opCode, target.uid))
                        fake.pkgOpModes.remove(Triple(opCode, target.uid, target.packageName))
                        uidMode?.let { fake.uidOpModes[Pair(opCode, target.uid)] = it }
                        packageMode?.let { fake.pkgOpModes[Triple(opCode, target.uid, target.packageName)] = it }

                        val outcome = enforcer.ensureAllowed(opCode, target)
                        if (target.hasDedicatedUid) {
                            assertTrue(outcome.status == Status.GRANTED || outcome.status == Status.ALREADY_ALLOWED)
                        }
                    }
                }
            }
        }

        assertTrue(fake.setModeCalls.isNotEmpty() && fake.setUidModeCalls.isNotEmpty())
        assertTrue(fake.setModeCalls.all { (_, _, mode) -> mode == PermissionFlagConstants.MODE_ALLOWED })
        assertTrue(fake.setUidModeCalls.all { (_, _, mode) -> mode == PermissionFlagConstants.MODE_ALLOWED })
    }

    @Test
    fun leavesAnOpThatFollowsAPermissionToThePermissionInBothModes() {
        fake.packagesByUser[0] = mutableListOf(dedicatedUidApp)
        for (dryRun in listOf(true, false)) {
            val enforcer = enforcer(dryRun = dryRun, followsPermission = { it == CAMERA_OP })

            fake.grantedPermissions.clear()
            val withoutPermission = enforcer.ensureAllowed(CAMERA_OP, dedicatedUidApp)
            assertEquals(Status.FOLLOWS_PERMISSION, withoutPermission.status)
            assertEquals(PermissionFlagConstants.MODE_IGNORED, withoutPermission.lastMode)

            fake.grantedPermissions.add(Triple(0, dedicatedUidApp.packageName, "android.permission.CAMERA"))
            assertEquals(Status.ALREADY_ALLOWED, enforcer.ensureAllowed(CAMERA_OP, dedicatedUidApp).status)

            assertEquals(Status.FOLLOWS_PERMISSION, enforcer.restoreAllowed(CAMERA_OP, dedicatedUidApp).status)
        }
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun turnsAFailedReadOrWriteIntoAFailureOutcome() {
        fake.failCalls("checkOperationRaw(92, 10500") { IllegalStateException("appops is busy") }
        val unreadable = enforcer().ensureAllowed(ALL_FILES_OP, sharedUidApp)
        assertEquals(Status.FAILED, unreadable.status)
        assertEquals("mode could not be read: IllegalStateException: appops is busy", unreadable.errorMessage)
        assertTrue(fake.mutatingCalls.isEmpty())

        fake.failCalls("setMode(92, 10501") { SecurityException("not allowed") }
        val unwritable = enforcer().ensureAllowed(ALL_FILES_OP, dedicatedUidApp)
        assertEquals(Status.FAILED, unwritable.status)
        assertEquals("SecurityException: not allowed", unwritable.errorMessage)
        assertEquals(PermissionFlagConstants.MODE_DEFAULT, unwritable.lastMode)
    }

    @Test
    fun abortsTheRunWhenSystemServerDiesDuringAReadOrAWrite() {
        fake.failCalls("checkOperationRaw(92, 10500") { DeadObjectException() }
        assertThrows(RunAbortedException::class.java) { enforcer().ensureAllowed(ALL_FILES_OP, sharedUidApp) }

        fake.failCalls("setMode(92, 10501") { DeadObjectException() }
        assertThrows(RunAbortedException::class.java) { enforcer().ensureAllowed(ALL_FILES_OP, dedicatedUidApp) }
    }

    @Test
    fun acceptsForegroundOnlyAccessWhenRestoringADefaultAllowedOp() {
        fake.uidOpModes[Pair(WAKE_LOCK_OP, dedicatedUidApp.uid)] = PermissionFlagConstants.MODE_FOREGROUND

        val restored = enforcer().restoreAllowed(WAKE_LOCK_OP, dedicatedUidApp)
        assertEquals(Status.GRANTED, restored.status)
        assertEquals(PermissionFlagConstants.MODE_FOREGROUND, restored.lastMode)
        assertEquals(listOf("setMode(40, 10501, com.example.dedicated, 0)"), fake.mutatingCalls)

        assertEquals(Status.WOULD_GRANT, enforcer(dryRun = true).restoreAllowed(WAKE_LOCK_OP, dedicatedUidApp).status)
        assertEquals(1, fake.mutatingCalls.size)
    }

    @Test
    fun setsAnInvertedOpToIgnoredOnlyOutsideAnAuditAndNeverForAPermissionDerivedOp() {
        enforcer().setPackageModeIgnored(AUTO_REVOKE_OP, sharedUidApp)
        assertEquals(listOf("setMode(97, 10500, com.example.shared, 1)"), fake.mutatingCalls)

        assertThrows(IllegalStateException::class.java) {
            enforcer(dryRun = true).setPackageModeIgnored(AUTO_REVOKE_OP, sharedUidApp)
        }
        assertThrows(IllegalStateException::class.java) {
            enforcer(followsPermission = { true }).setPackageModeIgnored(AUTO_REVOKE_OP, sharedUidApp)
        }
        assertEquals(1, fake.mutatingCalls.size)
    }

    @Test
    fun takesTheFirstReadFromTheSnapshotAndEveryReadBackFromThePlatform() {
        val reader = AppOpModeReader(
            appOpsGateway = fake,
            catalog = fake.appOpsCatalog,
            snapshotSwitchOps = setOf(RUN_IN_BACKGROUND_OP, ALL_FILES_OP),
            canaryPackagesPerUser = 0,
        )
        val enforcer = AppOpModeEnforcer(fake, dryRun = false, followsPermission = { false }, modeReader = reader)

        // Allowed according to the snapshot: no question to the platform about this op.
        assertEquals(Status.ALREADY_ALLOWED, enforcer.ensureAllowed(RUN_IN_BACKGROUND_OP, sharedUidApp).status)
        // Not allowed according to the snapshot: asked, written, and read back from the platform.
        assertEquals(Status.GRANTED, enforcer.ensureAllowed(ALL_FILES_OP, sharedUidApp).status)
        // The write dropped the snapshot of the uid, so from here on the platform is asked about it.
        assertEquals(Status.ALREADY_ALLOWED, enforcer.ensureAllowed(ALL_FILES_OP, sharedUidApp).status)
        assertEquals(Status.ALREADY_ALLOWED, enforcer.ensureAllowed(RUN_IN_BACKGROUND_OP, sharedUidApp).status)

        assertEquals(
            listOf(
                "getUidOpModes(10500, [63,92])",
                "getPackageOpModes(10500, com.example.shared, [63,92])",
                "checkOperationRaw(92, 10500, com.example.shared)",
                "setMode(92, 10500, com.example.shared, 0)",
                "checkOperationRaw(92, 10500, com.example.shared)",
                "checkOperationRaw(92, 10500, com.example.shared)",
                "checkOperationRaw(63, 10500, com.example.shared)",
            ),
            fake.calls,
        )
    }

    @Test
    fun dropsTheSnapshotOfAUidAlsoWhenItSetsTheInvertedOp() {
        val reader = AppOpModeReader(
            appOpsGateway = fake,
            catalog = fake.appOpsCatalog,
            snapshotSwitchOps = setOf(RUN_IN_BACKGROUND_OP),
            canaryPackagesPerUser = 0,
        )
        val enforcer = AppOpModeEnforcer(fake, dryRun = false, followsPermission = { false }, modeReader = reader)

        enforcer.ensureAllowed(RUN_IN_BACKGROUND_OP, sharedUidApp)
        enforcer.setPackageModeIgnored(AUTO_REVOKE_OP, sharedUidApp)
        enforcer.ensureAllowed(RUN_IN_BACKGROUND_OP, sharedUidApp)

        assertEquals(
            listOf(
                "getUidOpModes(10500, [63])",
                "getPackageOpModes(10500, com.example.shared, [63])",
                "setMode(97, 10500, com.example.shared, 1)",
                "checkOperationRaw(63, 10500, com.example.shared)",
            ),
            fake.calls,
        )
    }

    private fun enforcer(
        dryRun: Boolean = false,
        followsPermission: (Int) -> Boolean = { false },
    ) = AppOpModeEnforcer(fake, dryRun, followsPermission)

    private fun app(packageName: String, uid: Int, hasDedicatedUid: Boolean) = InstalledAppDescriptor(
        packageName = packageName,
        userId = 0,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = 36,
        hasDedicatedUid = hasDedicatedUid,
    )

    private companion object {
        const val CAMERA_OP = 26
        const val WAKE_LOCK_OP = 40
        const val RUN_IN_BACKGROUND_OP = 63
        const val ALL_FILES_OP = 92
        const val AUTO_REVOKE_OP = 97
        const val SENSITIVE_NOTIFICATIONS_OP = 148
    }
}
