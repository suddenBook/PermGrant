package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageToggleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stage 2 AppOps granting across declared special ops, UID conflict resolution,
 * stale normal-op recovery, safe undeclared ops, hazardous opt-in guardrail, and hard-blocked invariants.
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
                "android.permission.CAMERA",
            ),
        )
        fake.packagesByUser[0] = mutableListOf(dedicatedApp)
        fake.packagesByUid[10200] = listOf(dedicatedApp.packageName)
        // Simulate a blocking UID-level deny on MANAGE_EXTERNAL_STORAGE (op 92)
        fake.uidOpModes[Pair(92, 10200)] = PermissionFlagConstants.MODE_IGNORED
        // Simulate stale package-level ignore on granted CAMERA (op 26)
        fake.grantedPermissions.add(Triple(0, dedicatedApp.packageName, "android.permission.CAMERA"))
        fake.pkgOpModes[Triple(26, 10200, dedicatedApp.packageName)] = PermissionFlagConstants.MODE_IGNORED

        val stage = AppOpsStage(fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(
                stages = StageToggleConfig(
                    includeUndeclaredAppOps = true,
                    includeHazardousAppOps = false,
                ),
                dryRun = false,
            ),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(dedicatedApp)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        val metrics = result.perUserMetrics.single()
        assertEquals(0, metrics.failedCount)
        assertTrue(metrics.uidConflictsFixedCount >= 1)

        // Declared special op + UID conflict resolved
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(92, 10200, dedicatedApp.packageName))
        // Stale normal CAMERA op reset
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(26, 10200, dedicatedApp.packageName))
        // Permission-less safe undeclared op (QUERY_ALL_PACKAGES=91) granted
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(91, 10200, dedicatedApp.packageName))
        // Undeclared permission-backed special op (GET_USAGE_STATS=43) MUST NOT be sprayed onto non-declaring app
        assertFalse(fake.setModeCalls.any { it.first == 43 })

        // Hard-blocked op 97 (AUTO_REVOKE) MUST NEVER be touched by Stage 2
        assertFalse(fake.setModeCalls.any { it.first == 97 })
        // Hazardous ops (MOCK_LOCATION=58, WRITE_SMS=15, LEGACY_STORAGE=87, READ_DEVICE_IDENTIFIERS=89, COMPUTER_CONTROL=167) remain protected
        assertFalse(fake.setModeCalls.any { it.first in setOf(15, 58, 87, 89, 99, 167, 178, 182) })
        // Stage-owned ops (RUN_IN_BACKGROUND=63, ACCESS_RESTRICTED_SETTINGS=119, POWER_EXEMPT=128, RECEIVE_SENSITIVE_NOTIFICATIONS=148) not touched by Stage 2
        assertFalse(fake.setModeCalls.any { it.first in setOf(63, 70, 119, 128, 129, 148) })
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
        fake.packagesByUid[10201] = listOf(regularApp.packageName)
        fake.packagesByUid[1073] = listOf(networkStack.packageName)
        fake.packagesByUid[10195] = listOf(systemUi.packageName)

        val stage = AppOpsStage(fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(
                stages = StageToggleConfig(
                    includeUndeclaredAppOps = true,
                    includeHazardousAppOps = true,
                ),
                dryRun = false,
            ),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(regularApp, networkStack, systemUi)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        val metrics = result.perUserMetrics.single()
        assertEquals(0, metrics.failedCount)
        assertEquals(2, metrics.expectedSkippedCount)

        // Hazardous permission-less ops granted to non-persistent regular app when explicitly opted in
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(58, 10201, regularApp.packageName))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(167, 10201, regularApp.packageName))
        // LEGACY_STORAGE (87) is skipped for targetSdk >= 30 apps (scoped storage enforced by OS)
        assertFalse(fake.setModeCalls.any { it.first == 87 && it.second == regularApp.packageName })

        // Regression: MANAGE_EXTERNAL_STORAGE (92) and ACCESS_HID (178) MUST NEVER be touched on non-declaring apps
        assertFalse(fake.setModeCalls.any { it.first == 92 })
        assertFalse(fake.setUidModeCalls.any { it.first == 92 })
        assertFalse(fake.setModeCalls.any { it.first == 178 })

        // Regression: Core OS UID (networkstack) and persistent process (systemui) MUST NOT receive undeclared/hazardous ops
        assertFalse(fake.setModeCalls.any { it.second == networkStack.packageName })
        assertFalse(fake.setModeCalls.any { it.second == systemUi.packageName && it.first in setOf(58, 87, 91, 99, 167) })
        // Persistent process STILL receives its manifest-declared safe special op (SYSTEM_ALERT_WINDOW = 24)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(24, 10195, systemUi.packageName))

        // Hard-blocked op 97 & deprecated/empty/stage-owned slots STILL never set to MODE_ALLOWED
        assertFalse(fake.setModeCalls.any { it.first in setOf(96, 97, 132, 141, 148) })
    }

    @Test
    fun treatsBackgroundedModeForegroundRuntimeOpAsCleanUsingRawCheck() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor(
            packageName = "com.example.camera",
            userId = 0,
            uid = 10209,
            isSystemApp = false,
            targetSdkVersion = 37,
            requestedPermissions = listOf("android.permission.CAMERA"),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.packagesByUid[10209] = listOf(app.packageName)
        fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.CAMERA"))
        // Simulate AOSP foreground-only runtime grant: raw mode is MODE_FOREGROUND (4),
        // while live checkOperation() returns MODE_IGNORED (1) when backgrounded.
        fake.uidOpModes[Pair(26, 10209)] = PermissionFlagConstants.MODE_FOREGROUND

        val stage = AppOpsStage(fake, fake)
        val audit = stage.execute(
            StageExecutionContext(
                config = RunConfiguration(
                    stages = StageToggleConfig(
                        includeUndeclaredAppOps = false,
                        includeHazardousAppOps = false,
                    ),
                    dryRun = true,
                ),
                userIds = listOf(0),
                packagesByUser = mapOf(0 to listOf(app)),
                appOpsCatalog = fake.appOpsCatalog,
            ),
        ) { _, _, _ -> }

        assertEquals(0, audit.totalActionable())
        assertEquals(1, audit.totalAlreadyClean())
        assertEquals(0, audit.totalFailed())
    }

    @Test
    fun skipsSwitchAliasedWifiScanWhenGoverningCoarseLocationPermissionIsNotGranted() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor(
            packageName = "com.example.wifi",
            userId = 0,
            uid = 10210,
            isSystemApp = false,
            targetSdkVersion = 37,
            requestedPermissions = listOf("android.permission.ACCESS_WIFI_STATE"),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.packagesByUid[10210] = listOf(app.packageName)
        fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.ACCESS_WIFI_STATE"))
        fake.uidOpModes[Pair(0, 10210)] = PermissionFlagConstants.MODE_IGNORED

        val stage = AppOpsStage(fake, fake)
        val audit = stage.execute(
            StageExecutionContext(
                config = RunConfiguration(
                    stages = StageToggleConfig(
                        includeUndeclaredAppOps = false,
                        includeHazardousAppOps = false,
                    ),
                    dryRun = true,
                ),
                userIds = listOf(0),
                packagesByUser = mapOf(0 to listOf(app)),
                appOpsCatalog = fake.appOpsCatalog,
            ),
        ) { _, _, _ -> }

        assertEquals(0, audit.totalActionable())
        assertEquals(0, audit.totalFailed())
    }
}
