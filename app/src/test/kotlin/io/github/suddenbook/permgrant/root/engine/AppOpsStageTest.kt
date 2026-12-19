package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stage 2 AppOps granting across declared special ops, UID conflict resolution,
 * stale normal-op recovery, safe undeclared ops, hazardous opt-in guardrail, and hard-blocked invariants,
 * and that core OS uids and ops derived from a runtime permission are left alone.
 */
class AppOpsStageTest {
    @Test
    fun resolvesDedicatedUidConflictAndProtectsHazardousAndInvertedOpsByDefault() {
        val fake = FakeDeviceGateways()
        val dedicatedApp = InstalledAppDescriptor(
            packageName = "com.example.files",
            userId = 0,
            uid = 10200,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = listOf(
                "android.permission.MANAGE_EXTERNAL_STORAGE",
                "android.permission.WAKE_LOCK",
                "android.permission.CAMERA",
            ),
            hasDedicatedUid = true,
        )
        fake.packagesByUser[0] = mutableListOf(dedicatedApp)
        // Simulate a blocking UID-level deny on MANAGE_EXTERNAL_STORAGE (op 92)
        fake.uidOpModes[Pair(92, 10200)] = PermissionFlagConstants.MODE_IGNORED
        // Simulate stale package-level ignore on WAKE_LOCK (op 40), whose normal permission the package holds
        fake.grantedPermissions.add(Triple(0, dedicatedApp.packageName, "android.permission.WAKE_LOCK"))
        fake.pkgOpModes[Triple(40, 10200, dedicatedApp.packageName)] = PermissionFlagConstants.MODE_IGNORED

        val metrics = runStage(fake, undeclared = true, hazardous = false, dryRun = false)
        assertEquals(0, metrics.failedCount)
        assertEquals(1, metrics.uidConflictsFixedCount)
        assertEquals(1, metrics.breakdownByKey["MANAGE_EXTERNAL_STORAGE"])
        assertEquals(1, metrics.breakdownByKey["WAKE_LOCK"])

        // Declared special op + UID conflict resolved
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(92, 10200, dedicatedApp.packageName))
        // Stale normal WAKE_LOCK op restored
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(40, 10200, dedicatedApp.packageName))
        // Permission-less safe undeclared op (QUERY_ALL_PACKAGES=91) granted
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(91, 10200, dedicatedApp.packageName))
        // Undeclared permission-backed special op (GET_USAGE_STATS=43) MUST NOT be sprayed onto non-declaring app
        assertFalse(fake.setModeCalls.any { it.first == 43 })

        // Hard-blocked op 97 (AUTO_REVOKE) MUST NEVER be touched by Stage 2
        assertFalse(fake.setModeCalls.any { it.first == 97 })
        // Hazardous ops (MOCK_LOCATION=58, WRITE_SMS=15, LEGACY_STORAGE=87, READ_DEVICE_IDENTIFIERS=89,
        // COMPUTER_CONTROL=167) remain protected
        assertFalse(fake.setModeCalls.any { it.first in setOf(15, 58, 87, 89, 99, 167, 178, 182) })
        // Stage-owned ops (RUN_IN_BACKGROUND=63, ACCESS_RESTRICTED_SETTINGS=119, POWER_EXEMPT=128,
        // RECEIVE_SENSITIVE_NOTIFICATIONS=148) not touched by Stage 2
        assertFalse(fake.setModeCalls.any { it.first in setOf(63, 70, 119, 128, 129, 148) })
        // Every write on the way to ALLOWED is ALLOWED itself
        assertTrue(fake.setModeCalls.all { it.third == PermissionFlagConstants.MODE_ALLOWED })
        assertTrue(fake.setUidModeCalls.all { it.third == PermissionFlagConstants.MODE_ALLOWED })
    }

    @Test
    fun enablesHazardousPermissionlessOpsOnlyWhenOptedInAndProtectsCorePersistentAndNonDeclaringApps() {
        val fake = FakeDeviceGateways()
        val regularApp = InstalledAppDescriptor(
            packageName = "com.example.poweruser",
            userId = 0,
            uid = 10201,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = emptyList(),
        )
        val networkStack = InstalledAppDescriptor(
            packageName = "com.google.android.networkstack",
            userId = 0,
            uid = 1073,
            isSystemApp = true,
            targetSdkVersion = 37,
            requestedPermissions = emptyList(),
            isPersistent = true,
        )
        val systemUi = InstalledAppDescriptor(
            packageName = "com.android.systemui",
            userId = 0,
            uid = 10195,
            isSystemApp = true,
            targetSdkVersion = 37,
            requestedPermissions = listOf("android.permission.SYSTEM_ALERT_WINDOW"),
            isPersistent = true,
        )
        fake.packagesByUser[0] = mutableListOf(regularApp, networkStack, systemUi)

        val metrics = runStage(fake, undeclared = true, hazardous = true, dryRun = false)
        assertEquals(0, metrics.failedCount)
        assertEquals(2, metrics.expectedSkippedCount)
        assertEquals(3, metrics.packagesEvaluated)

        // Hazardous permission-less ops granted to non-persistent regular app when explicitly opted in
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(58, 10201, regularApp.packageName))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(167, 10201, regularApp.packageName))
        // LEGACY_STORAGE (87) is skipped for targetSdk >= 30 apps (scoped storage enforced by OS)
        assertFalse(fake.setModeCalls.any { it.first == 87 && it.second == regularApp.packageName })

        // Regression: MANAGE_EXTERNAL_STORAGE (92) and ACCESS_HID (178) MUST NEVER be touched on non-declaring apps
        assertFalse(fake.setModeCalls.any { it.first == 92 })
        assertFalse(fake.setUidModeCalls.any { it.first == 92 })
        assertFalse(fake.setModeCalls.any { it.first == 178 })

        // Regression: Core OS UID (networkstack) and persistent process (systemui) MUST NOT receive
        // undeclared/hazardous ops
        assertFalse(fake.setModeCalls.any { it.second == networkStack.packageName })
        assertFalse(
            fake.setModeCalls.any { it.second == systemUi.packageName && it.first in setOf(58, 87, 91, 99, 167) },
        )
        // Persistent process STILL receives its manifest-declared safe special op (SYSTEM_ALERT_WINDOW = 24)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(24, 10195, systemUi.packageName))

        // Hard-blocked op 97 & deprecated/empty/stage-owned slots STILL never set to MODE_ALLOWED
        assertFalse(fake.setModeCalls.any { it.first in setOf(96, 97, 132, 141, 148) })
    }

    @Test
    fun skipsACoreUidOncePerPackageWithoutReadingOrWritingAnyOfItsOps() {
        val fake = FakeDeviceGateways()
        val phone = InstalledAppDescriptor(
            packageName = "com.android.phone",
            userId = 0,
            uid = 1001,
            isSystemApp = true,
            targetSdkVersion = 37,
            requestedPermissions = listOf(
                "android.permission.MANAGE_EXTERNAL_STORAGE",
                "android.permission.SYSTEM_ALERT_WINDOW",
                "android.permission.WAKE_LOCK",
            ),
            hasDedicatedUid = true,
        )
        fake.packagesByUser[0] = mutableListOf(phone)
        fake.grantedPermissions.add(Triple(0, phone.packageName, "android.permission.WAKE_LOCK"))
        fake.pkgOpModes[Triple(40, 1001, phone.packageName)] = PermissionFlagConstants.MODE_IGNORED

        for (dryRun in listOf(true, false)) {
            val metrics = runStage(fake, undeclared = true, hazardous = true, dryRun = dryRun)
            assertEquals(1, metrics.expectedSkippedCount)
            assertEquals(1, metrics.packagesEvaluated)
            assertEquals(0, metrics.actionableCount + metrics.alreadyCleanCount + metrics.failedCount)
        }
        assertTrue(fake.calls.isEmpty())
    }

    @Test
    fun leavesOpsDerivedFromARuntimePermissionToThePermissionWithoutCountingThem() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor(
            packageName = "com.example.camera",
            userId = 0,
            uid = 10209,
            isSystemApp = false,
            targetSdkVersion = 37,
            requestedPermissions = listOf(
                "android.permission.CAMERA",
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_WIFI_STATE",
                "android.permission.POST_NOTIFICATIONS",
            ),
            hasDedicatedUid = true,
        )
        fake.packagesByUser[0] = mutableListOf(app)
        // CAMERA (26) and COARSE_LOCATION (0) mirror their permission; WIFI_SCAN (10) switches on COARSE_LOCATION.
        fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.ACCESS_WIFI_STATE"))
        fake.pkgOpModes[Triple(26, 10209, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        fake.uidOpModes[Pair(0, 10209)] = PermissionFlagConstants.MODE_IGNORED

        for (dryRun in listOf(true, false)) {
            val metrics = runStage(fake, undeclared = false, hazardous = false, dryRun = dryRun)
            assertEquals(StageUserMetrics(userId = 0, packagesEvaluated = 1), metrics)
        }
        assertTrue(fake.calls.isEmpty())
    }

    @Test
    fun treatsAForegroundOnlyModeOfADefaultAllowedOpAsCleanUsingTheRawCheck() {
        val fake = FakeDeviceGateways()
        val app = wakeLockApp(fake)
        // The raw mode is MODE_FOREGROUND (4), while the live checkOperation() answers MODE_IGNORED (1) in the
        // background.
        fake.uidOpModes[Pair(40, app.uid)] = PermissionFlagConstants.MODE_FOREGROUND

        val audit = runStage(fake, undeclared = false, hazardous = false, dryRun = true)

        assertEquals(0, audit.actionableCount)
        assertEquals(1, audit.alreadyCleanCount)
        assertEquals(0, audit.failedCount)
    }

    @Test
    fun restoresAStaleDefaultAllowedOpThroughTheUidModeOnADedicatedUid() {
        val fake = FakeDeviceGateways()
        val app = wakeLockApp(fake, hasDedicatedUid = true)
        fake.uidOpModes[Pair(40, app.uid)] = PermissionFlagConstants.MODE_ERRORED

        val audit = runStage(fake, undeclared = false, hazardous = false, dryRun = true)
        assertEquals(1, audit.actionableCount)
        assertTrue(fake.mutatingCalls.isEmpty())

        val grant = runStage(fake, undeclared = false, hazardous = false, dryRun = false)
        assertEquals(1, grant.actionableCount)
        assertEquals(1, grant.uidConflictsFixedCount)
        assertEquals(0, grant.failedCount)
        assertEquals(
            listOf("setMode(40, 10210, com.example.wakeful, 0)", "setUidMode(40, 10210, 0)"),
            fake.mutatingCalls,
        )
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperationRaw(40, app.uid, app.packageName))
    }

    @Test
    fun countsAStaleOpThatStaysBlockedAsAFailureWithASample() {
        val fake = FakeDeviceGateways()
        val app = wakeLockApp(fake)
        fake.pkgOpModes[Triple(40, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        fake.restrictedUids.add(app.uid)

        val metrics = runStage(fake, undeclared = false, hazardous = false, dryRun = false)

        assertEquals(0, metrics.actionableCount)
        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.wakeful | WAKE_LOCK -> mode stayed at 1 after writing ALLOWED; a user restriction or " +
                    "suspension may be forcing it; the uid is shared, so its uid-level mode was left alone",
            ),
            metrics.errorSamples,
        )
    }

    @Test
    fun countsAFailedModeOrPermissionReadInsteadOfTreatingTheOpAsCleanOrSkipped() {
        val unreadableMode = FakeDeviceGateways()
        wakeLockApp(unreadableMode)
        unreadableMode.failCalls("checkOperationRaw(40")
        val modeMetrics = runStage(unreadableMode, undeclared = false, hazardous = false, dryRun = true)
        assertEquals(1, modeMetrics.failedCount)
        assertEquals(0, modeMetrics.alreadyCleanCount)
        assertEquals(
            listOf("com.example.wakeful | WAKE_LOCK -> IllegalStateException: simulated failure"),
            modeMetrics.errorSamples,
        )

        val unreadablePermission = FakeDeviceGateways()
        val app = wakeLockApp(unreadablePermission)
        unreadablePermission.pkgOpModes[Triple(40, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        unreadablePermission.failCalls("checkPermission(android.permission.WAKE_LOCK")
        val permissionMetrics = runStage(unreadablePermission, undeclared = false, hazardous = false, dryRun = false)
        assertEquals(1, permissionMetrics.failedCount)
        assertEquals(0, permissionMetrics.expectedSkippedCount)
        assertTrue(unreadablePermission.mutatingCalls.isEmpty())
    }

    @Test
    fun leavesABlockedOpAloneWhileAGoverningPermissionIsNotHeld() {
        val fake = FakeDeviceGateways()
        // An op that switches on another op whose own permission must be held too.
        fake.appOpsCatalog = fake.appOpsCatalog + listOf(
            AppOpDescriptor(200, "SCAN_ALIAS", "android:scan_alias", "com.example.permission.SCAN", 0, 201),
            AppOpDescriptor(201, "SCAN_SWITCH", "android:scan_switch", "com.example.permission.SWITCH", 0, 201),
        )
        val app = InstalledAppDescriptor(
            packageName = "com.example.scanner",
            userId = 0,
            uid = 10211,
            isSystemApp = false,
            targetSdkVersion = 37,
            requestedPermissions = listOf("com.example.permission.SCAN"),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.grantedPermissions.add(Triple(0, app.packageName, "com.example.permission.SCAN"))
        fake.pkgOpModes[Triple(201, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

        val blocked = runStage(fake, undeclared = false, hazardous = false, dryRun = false)
        assertEquals(1, blocked.expectedSkippedCount)
        assertEquals(1, blocked.breakdownByKey[AppOpsStage.PERMISSION_NOT_GRANTED_KEY])
        assertEquals(0, blocked.actionableCount + blocked.failedCount)
        assertTrue(fake.mutatingCalls.isEmpty())

        fake.grantedPermissions.add(Triple(0, app.packageName, "com.example.permission.SWITCH"))
        val restored = runStage(fake, undeclared = false, hazardous = false, dryRun = false)
        assertEquals(1, restored.actionableCount)
        assertEquals(1, restored.breakdownByKey["SCAN_ALIAS"])
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperationRaw(200, app.uid, app.packageName))
    }

    private fun wakeLockApp(fake: FakeDeviceGateways, hasDedicatedUid: Boolean = false): InstalledAppDescriptor {
        val app = InstalledAppDescriptor(
            packageName = "com.example.wakeful",
            userId = 0,
            uid = 10210,
            isSystemApp = false,
            targetSdkVersion = 37,
            requestedPermissions = listOf("android.permission.WAKE_LOCK"),
            hasDedicatedUid = hasDedicatedUid,
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.WAKE_LOCK"))
        return app
    }

    private fun runStage(
        fake: FakeDeviceGateways,
        undeclared: Boolean,
        hazardous: Boolean,
        dryRun: Boolean,
    ): StageUserMetrics {
        val context = fake.stageContext(
            RunConfiguration(
                stages = StageToggleConfig(includeUndeclaredAppOps = undeclared, includeHazardousAppOps = hazardous),
                dryRun = dryRun,
            ),
        )
        return AppOpsStage(fake).execute(context) { _, _, _ -> }.perUserMetrics.single()
    }
}
