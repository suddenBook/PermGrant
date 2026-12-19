package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.GrantScopeConfig
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.model.StageToggleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies end-to-end BatchPermissionEngine orchestration, exclusion filtering, progress streaming,
 * cancellation handling, and post-grant AppOps persistence flushing.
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
            appOpsGateway = fake,
            appOpsPersistenceGateway = fake,
            stages = listOf(
                RuntimePermissionStage(fake, fake),
                AppOpsStage(fake, fake),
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
        val engine = BatchPermissionEngine(
            userGateway = fake,
            packageGateway = fake,
            appOpsGateway = fake,
            appOpsPersistenceGateway = fake,
            stages = listOf(RuntimePermissionStage(fake, fake)),
        )
        val report = engine.execute(
            config = RunConfiguration(dryRun = false),
            isCancelled = { true },
        )
        assertTrue(report.cancelled)
        assertTrue(report.stageResults.isEmpty())
    }

    @Test
    fun alwaysProtectsSelfPackageFromMutationAcrossAllStages() {
        val fake = FakeDeviceGateways()
        fake.packagesByUser[0] = mutableListOf(
            InstalledAppDescriptor("io.github.suddenbook.permgrant", 0, 10233, false, 37, listOf("android.permission.CAMERA")),
            InstalledAppDescriptor("com.example.other", 0, 10234, false, 37, listOf("android.permission.CAMERA")),
        )
        val engine = BatchPermissionEngine(
            userGateway = fake,
            packageGateway = fake,
            appOpsGateway = fake,
            appOpsPersistenceGateway = fake,
            stages = listOf(
                RuntimePermissionStage(fake, fake),
                AppOpsStage(fake, fake),
            ),
            selfPackageName = "io.github.suddenbook.permgrant",
        )
        val report = engine.execute(
            config = RunConfiguration(
                stages = StageToggleConfig(
                    runtimePermissions = true,
                    appOps = true,
                    includeUndeclaredAppOps = true,
                    includeHazardousAppOps = true,
                ),
                dryRun = false,
            ),
        )
        assertEquals(0, report.stageResults.sumOf { it.totalFailed() })
        assertTrue(Triple(0, "com.example.other", "android.permission.CAMERA") in fake.grantedPermissions)
        assertFalse(Triple(0, "io.github.suddenbook.permgrant", "android.permission.CAMERA") in fake.grantedPermissions)
        assertFalse(fake.setModeCalls.any { it.second == "io.github.suddenbook.permgrant" })
    }
}
