package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stage 1 runtime permission ordering, restricted allowlist fallback, flag cleanup, and dry-run parity.
 */
class RuntimePermissionStageTest {
    @Test
    fun grantsInOrderAllowlistsRestrictedAndClearsBlockingFlags() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor(
            packageName = "com.example.full",
            userId = 0,
            uid = 10123,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = listOf(
                "android.permission.ACCESS_BACKGROUND_LOCATION",
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.READ_SMS",
                "android.permission.INTERNET",
            ),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.permissionFlags[Triple(0, app.packageName, "android.permission.READ_MEDIA_IMAGES")] =
            PermissionFlagConstants.FLAG_PERMISSION_REVOKE_WHEN_REQUESTED or
                PermissionFlagConstants.FLAG_PERMISSION_AUTO_REVOKED

        val stage = RuntimePermissionStage(fake, fake)

        // Dry run must detect all 5 dangerous permissions without mutating anything.
        val auditCtx = StageExecutionContext(
            config = RunConfiguration(dryRun = true),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(app)),
            appOpsCatalog = fake.appOpsCatalog,
        )
        val auditResult = stage.execute(auditCtx) { _, _, _ -> }
        assertEquals(5, auditResult.totalActionable())
        assertTrue(fake.grantedPermissions.isEmpty())

        // Real run must grant in exact priority order, allowlist READ_SMS, and strip blocking flags.
        val grantCtx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(app)),
            appOpsCatalog = fake.appOpsCatalog,
        )
        val grantResult = stage.execute(grantCtx) { _, _, _ -> }
        val metrics = grantResult.perUserMetrics.single()
        assertEquals(5, metrics.actionableCount)
        assertEquals(1, metrics.allowlistedCount)
        assertEquals(1, metrics.flagsClearedCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(0, fake.getPermissionFlags(app.packageName, "android.permission.READ_MEDIA_IMAGES", 0))

        val order = fake.grantCallOrder
        assertTrue(
            order.indexOf("${app.packageName}:android.permission.READ_MEDIA_VISUAL_USER_SELECTED") <
                order.indexOf("${app.packageName}:android.permission.READ_MEDIA_IMAGES"),
        )
        assertTrue(
            order.indexOf("${app.packageName}:android.permission.ACCESS_FINE_LOCATION") <
                order.indexOf("${app.packageName}:android.permission.ACCESS_BACKGROUND_LOCATION"),
        )
    }

    @Test
    fun treatsAlreadyGrantedSystemFixedPermissionAsCleanEvenWithTransientFlags() {
        val fake = FakeDeviceGateways()
        val app = InstalledAppDescriptor(
            packageName = "com.android.system.fixed",
            userId = 0,
            uid = 10199,
            isSystemApp = true,
            targetSdkVersion = 37,
            requestedPermissions = listOf("android.permission.CAMERA"),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.CAMERA"))
        fake.permissionFlags[Triple(0, app.packageName, "android.permission.CAMERA")] =
            PermissionFlagConstants.FLAG_PERMISSION_SYSTEM_FIXED or
                PermissionFlagConstants.FLAG_PERMISSION_REVOKE_WHEN_REQUESTED

        val stage = RuntimePermissionStage(fake, fake)
        val audit = stage.execute(
            StageExecutionContext(
                config = RunConfiguration(dryRun = true),
                userIds = listOf(0),
                packagesByUser = mapOf(0 to listOf(app)),
                appOpsCatalog = fake.appOpsCatalog,
            ),
        ) { _, _, _ -> }
        assertEquals(0, audit.totalActionable())
        assertEquals(1, audit.totalAlreadyClean())
    }
}
