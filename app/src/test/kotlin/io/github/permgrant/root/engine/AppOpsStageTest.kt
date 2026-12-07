package io.github.permgrant.root.engine

import io.github.permgrant.core.PermissionFlagConstants
import io.github.permgrant.fakes.FakeDeviceGateways
import io.github.permgrant.model.InstalledAppDescriptor
import io.github.permgrant.model.RunConfiguration
import io.github.permgrant.model.StageToggleConfig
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
        // Safe undeclared special ops (GET_USAGE_STATS=43, QUERY_ALL_PACKAGES=91) granted
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(43, 10200, dedicatedApp.packageName))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(91, 10200, dedicatedApp.packageName))

        // Hard-blocked op 97 (AUTO_REVOKE) MUST NEVER be touched by Stage 2
        assertFalse(fake.setModeCalls.any { it.first == 97 })
        // Hazardous ops (MOCK_LOCATION=58, WRITE_SMS=15, LEGACY_STORAGE=87, COMPUTER_CONTROL=167) remain protected
        assertFalse(fake.setModeCalls.any { it.first in setOf(15, 58, 87, 99, 167) })
        // Stage-owned ops (RUN_IN_BACKGROUND=63, ACCESS_RESTRICTED_SETTINGS=119, POWER_EXEMPT=128) not touched by Stage 2
        assertFalse(fake.setModeCalls.any { it.first in setOf(63, 70, 119, 128, 129) })
    }

    @Test
    fun enablesHazardousOpsOnlyWhenExplicitlyOptedInWhileKeepingHardBlockedSafe() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor(
            packageName = "com.example.poweruser",
            userId = 0,
            uid = 10201,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = emptyList(),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.packagesByUid[10201] = listOf(app.packageName)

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
            packagesByUser = mapOf(0 to listOf(app)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        stage.execute(ctx) { _, _, _ -> }

        // Hazardous ops granted when user explicitly enabled opt-in override
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(58, 10201, app.packageName))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(167, 10201, app.packageName))
        // Hard-blocked op 97 & deprecated/empty slots STILL never set to MODE_ALLOWED
        assertFalse(fake.setModeCalls.any { it.first in setOf(96, 97, 132, 141) })
    }
}
