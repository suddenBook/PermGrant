package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stages 5, 6, 7, and 8: Background Data, Auto-Revoke/Hibernation, Restricted Settings/ECM,
 * and Battery / Doze Whitelist.
 */
class SystemExemptionStagesTest {
    @Test
    fun backgroundDataStageClearsRejectAddsAllowAndSkipsCoreUids() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor("com.example.sync", 0, 10400, isSystemApp = false, targetSdkVersion = 36)
        val core = InstalledAppDescriptor("android", 0, 1000, isSystemApp = true, targetSdkVersion = 37)
        fake.packagesByUser[0] = mutableListOf(app, core)
        fake.uidNetPolicies[10400] = PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND
        fake.pkgOpModes[Triple(70, 10400, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

        val stage = BackgroundDataStage(fake, fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(app, core)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        val metrics = result.perUserMetrics.single()
        assertEquals(0, metrics.failedCount)
        assertEquals(1, metrics.expectedSkippedCount)
        assertEquals(PermissionFlagConstants.NETWORK_POLICY_ALLOW_METERED_BACKGROUND, fake.uidNetPolicies[10400])
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(70, 10400, app.packageName))
    }

    @Test
    fun autoRevokeStageUsesInvertedModeIgnoredFallbackSeparatesCoreUidsAndUnhibernates() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor("com.example.rare", 0, 10401, isSystemApp = false, targetSdkVersion = 36)
        val core = InstalledAppDescriptor("com.android.system", 0, 1000, isSystemApp = true, targetSdkVersion = 37)
        fake.packagesByUser[0] = mutableListOf(app, core)
        fake.autoRevokePermMgrRejects.add(app.packageName)
        fake.hibernatingByUser.add(Pair(0, app.packageName))
        fake.hibernatingGlobally.add(app.packageName)

        val stage = AutoRevokeHibernationStage(fake, fake, fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(app, core)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        val metrics = result.perUserMetrics.single()
        assertEquals(0, metrics.failedCount)
        assertEquals(1, metrics.expectedSkippedCount)
        assertTrue(fake.isAutoRevokeExempted(app.packageName, 0))
        assertEquals(PermissionFlagConstants.MODE_IGNORED, fake.checkOperation(97, app.uid, app.packageName))
        assertFalse(fake.isHibernatingForUser(app.packageName, 0))
        assertFalse(fake.isHibernatingGlobally(app.packageName))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(129, app.uid, app.packageName))
    }

    @Test
    fun restrictedSettingsStageClearsEcmAndGrantsAppOp119WithApi33Fallback() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor("com.example.sideload", 0, 10402, isSystemApp = false, targetSdkVersion = 36)
        fake.packagesByUser[0] = mutableListOf(app)
        fake.ecmRestricted.add(Pair(0, app.packageName))

        val stage = RestrictedSettingsStage(fake, fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(app)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        assertEquals(0, result.totalFailed())
        assertFalse(fake.isRestricted(app.packageName, PermissionFlagConstants.ECM_PROBE_SETTING_ACCESSIBILITY, 0))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(119, app.uid, app.packageName))
    }

    @Test
    fun batteryWhitelistStageFallsBackToSingleCallsWhenBatchFails() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor("com.example.alarm", 0, 10403, isSystemApp = false, targetSdkVersion = 36)
        fake.packagesByUser[0] = mutableListOf(app)
        fake.failBatchPowerWhitelist = true

        val stage = BatteryWhitelistStage(fake, fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(app)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        assertEquals(0, result.totalFailed())
        assertTrue(app.packageName in fake.getFullPowerWhitelist())
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(128, app.uid, app.packageName))
    }

    @Test
    fun skipsCoreSystemUidsConsistentlyAcrossAuditAndGrantInStages6Through8() {
        val fake = FakeDeviceGateways()
        val core = InstalledAppDescriptor("android", 0, 1000, isSystemApp = true, targetSdkVersion = 37, isPersistent = true)
        fake.packagesByUser[0] = mutableListOf(core)

        val stages = listOf(
            AutoRevokeHibernationStage(fake, fake, fake, fake),
            RestrictedSettingsStage(fake, fake, fake),
            BatteryWhitelistStage(fake, fake, fake),
        )
        for (stage in stages) {
            val audit = stage.execute(
                StageExecutionContext(
                    config = RunConfiguration(dryRun = true),
                    userIds = listOf(0),
                    packagesByUser = mapOf(0 to listOf(core)),
                    appOpsCatalog = fake.appOpsCatalog,
                ),
            ) { _, _, _ -> }
            val grant = stage.execute(
                StageExecutionContext(
                    config = RunConfiguration(dryRun = false),
                    userIds = listOf(0),
                    packagesByUser = mapOf(0 to listOf(core)),
                    appOpsCatalog = fake.appOpsCatalog,
                ),
            ) { _, _, _ -> }

            assertEquals("Stage ${stage.stageId} audit actionable mismatch", 0, audit.totalActionable())
            assertEquals("Stage ${stage.stageId} grant actionable mismatch", 0, grant.totalActionable())
            assertEquals(1, audit.perUserMetrics.single().expectedSkippedCount)
            assertEquals(1, grant.perUserMetrics.single().expectedSkippedCount)
        }
        assertFalse("android" in fake.getFullPowerWhitelist())
    }
}
