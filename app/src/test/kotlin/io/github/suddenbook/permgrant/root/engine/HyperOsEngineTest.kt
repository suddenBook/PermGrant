package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs the stages together on a simulated HyperOS device. */
class HyperOsEngineTest {
    private val app = InstalledAppDescriptor(
        packageName = "com.example.chat",
        userId = 0,
        uid = 10_900,
        isSystemApp = false,
        targetSdkVersion = 36,
        requestedPermissions = listOf(
            "android.permission.CAMERA",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.INTERNET",
        ),
        hasDedicatedUid = true,
    )

    @Test
    fun anAuditCountsAnOpBehindAPermissionOnceLikeTheGrantAfterIt() {
        val appList = "com.android.permission.GET_INSTALLED_APPS"
        val listing = app.copy(requestedPermissions = app.requestedPermissions + appList)
        val device = Device(listing)
        device.fake.dangerousPermissions += appList

        val (audit, grant) = listOf(true, false).map { dryRun ->
            device.run(dryRun).stageResults.associate { it.stageId to it.totalActionable() }
        }

        for (stageId in listOf(StageId.RUNTIME_PERMISSIONS, StageId.HYPEROS_PERMISSIONS)) {
            assertEquals("$stageId", grant[stageId], audit[stageId])
        }
    }

    /** One simulated device with one app, on which every stage finds something to do. */
    private class Device(app: InstalledAppDescriptor) {
        val fake = FakeDeviceGateways().apply {
            packagesByUser[0] = mutableListOf(app)
            becomeHyperOs(app)
        }

        fun run(dryRun: Boolean): BatchRunReport {
            val enforcingOps = HyperOsRuntimePermissions.ENFORCING_OPS
            return BatchPermissionEngine(
                userGateway = fake,
                packageGateway = fake,
                permissionGateway = fake,
                appOpsGateway = fake,
                appOpsPersistenceGateway = fake,
                stages = StageRunOrder.arrange(
                    listOf(
                        RuntimePermissionStage(fake, fake, enforcingOps),
                        AppOpsStage(fake),
                        NotificationStage(fake),
                        NotificationAccessStage(fake, fake, reconnectsListeners = true),
                        BackgroundDataStage(fake),
                        AutoRevokeHibernationStage(fake, fake),
                        RestrictedSettingsStage(fake),
                        BatteryWhitelistStage(fake),
                        HyperOsPermissionStage(fake, fake, fake, fake, enforcingOps),
                        HyperOsAutostartStage(fake, fake),
                    ),
                    isHyperOs = true,
                ),
            ).execute(RunConfiguration(dryRun = dryRun))
        }
    }
}
