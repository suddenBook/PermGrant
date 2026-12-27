package io.github.suddenbook.permgrant.root.engine

import android.app.NotificationManager
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.fakes.FakeNetworkAccessGateway
import io.github.suddenbook.permgrant.fakes.FakeNotificationDisplay
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageToggleConfig
import io.github.suddenbook.permgrant.root.gateway.NetworkAccessGateway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs the stages together on a simulated HyperOS device that takes back whatever is not on record as the user's
 * decision, on each kind of build: for China or international, with the current or the earlier permission manager.
 */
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
    fun whatIsGrantedSurvivesAnUpdateOfTheAppOnEveryKindOfBuild() {
        for (isInternational in listOf(false, true)) {
            for (isEarlierPermissionManager in listOf(false, true)) {
                val build = "international=$isInternational, earlier=$isEarlierPermissionManager"
                val device = Device(app, isInternational, isEarlierPermissionManager)

                val audit = device.run(dryRun = true)
                assertEquals(build, emptyList<String>(), device.fake.mutatingCalls)
                assertEquals(build, emptyList<String>(), device.display.changes + device.network.changes)
                for (stageId in StageId.entries.filter { it.isHyperOsOnly }) {
                    // International builds start with every notification switch on.
                    if (isInternational && stageId == StageId.HYPEROS_NOTIFICATION_DISPLAY) continue
                    assertTrue("$build: $stageId", stageId in pendingStages(audit))
                }

                assertEquals(build, emptyList<String>(), errorsOf(device.run(dryRun = false)))
                assertEquals(build, emptyList<StageId>(), pendingStages(device.run(dryRun = true)))

                device.fake.restoreHyperOsDefaults(app)
                assertEquals(build, emptyList<StageId>(), pendingStages(device.run(dryRun = true)))
            }
        }
    }

    @Test
    fun recordingTakesNothingBackWhenOnlySomeStagesAreOn() {
        val device = Device(app, isInternational = false, isEarlierPermissionManager = true)
        device.fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.CAMERA"))
        val onlyAutostart = StageId.entries.fold(StageToggleConfig()) { config, stageId ->
            config.withStage(stageId, stageId == StageId.HYPEROS_AUTOSTART || stageId == StageId.HYPEROS_GRANT_RECORD)
        }

        val report = device.run(dryRun = false, stages = onlyAutostart)

        assertEquals(emptyList<String>(), errorsOf(report))
        assertTrue(Triple(0, app.packageName, "android.permission.CAMERA") in device.fake.grantedPermissions)
        assertTrue(Triple(0, app.packageName, 14) in device.fake.records)
    }

    @Test
    fun anAuditCountsAnOpBehindAPermissionOnceLikeTheGrantAfterIt() {
        val appList = "com.android.permission.GET_INSTALLED_APPS"
        val listing = app.copy(requestedPermissions = app.requestedPermissions + appList)
        val device = Device(listing, isInternational = false, isEarlierPermissionManager = false)
        device.fake.dangerousPermissions += appList

        val (audit, grant) = listOf(true, false).map { dryRun ->
            device.run(dryRun).stageResults.associate { it.stageId to it.totalActionable() }
        }

        for (stageId in listOf(StageId.RUNTIME_PERMISSIONS, StageId.HYPEROS_PERMISSIONS)) {
            assertEquals("$stageId", grant[stageId], audit[stageId])
        }
    }

    @Test
    fun aHiddenAppGetsEverythingButItsNotificationsAndIsNotListedAgain() {
        for (isInternational in listOf(false, true)) {
            for (isEarlierPermissionManager in listOf(false, true)) {
                val build = "international=$isInternational, earlier=$isEarlierPermissionManager"
                val device = Device(app, isInternational, isEarlierPermissionManager)
                device.fake.hiddenApps.add(0 to app.packageName)

                assertEquals(build, emptyList<String>(), errorsOf(device.run(dryRun = false)))

                assertEquals(
                    build,
                    setOf(Triple(0, app.packageName, "android.permission.CAMERA")),
                    device.fake.grantedPermissions,
                )
                assertEquals(build, emptyMap<Pair<Int, String>, Boolean>(), device.fake.notificationsEnabled)
                assertEquals(build, emptyList<String>(), device.display.changes)
                assertEquals(build, emptyList<StageId>(), pendingStages(device.run(dryRun = true)))
            }
        }
    }

    /** One simulated device with one app, on which every stage finds something to do. */
    private class Device(app: InstalledAppDescriptor, isInternational: Boolean, isEarlierPermissionManager: Boolean) {
        val fake = FakeDeviceGateways().apply {
            packagesByUser[0] = mutableListOf(app)
            this.isInternational = isInternational
            recordingAppliesEverything = isEarlierPermissionManager && !isInternational
            becomeHyperOs(app)
        }
        val display = FakeNotificationDisplay(fake).apply {
            startsFiltered = !isInternational
            channels[app.uid to app.packageName] =
                listOf(NotificationChannelDescriptor("messages", NotificationManager.IMPORTANCE_HIGH))
        }
        val network = FakeNetworkAccessGateway(listOf(app)).apply { cutOff(app, NetworkAccessGateway.Network.WIFI) }

        fun run(
            dryRun: Boolean,
            stages: StageToggleConfig = StageToggleConfig(batteryWhitelist = true, hyperOsBattery = true),
        ): BatchRunReport {
            fake.mutatingCalls.clear()
            val enforcingOps = if (fake.isInternational) emptyMap() else HyperOsRuntimePermissions.ENFORCING_OPS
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
                        HyperOsGrantRecordStage(fake, fake, fake, fake, fake, pause = {}),
                        HyperOsNotificationDisplayStage(
                            filterGateway = display,
                            settingsGateway = display,
                            appOpsGateway = fake,
                            platformGateway = fake,
                            sdkInt = 36,
                            pause = { display.letTimePass() },
                        ),
                        HyperOsNetworkStage(network, pause = {}),
                        HyperOsBatteryStage(fake, fake),
                    ),
                    isHyperOs = true,
                ),
                hiddenAppsGateway = fake,
            ).execute(RunConfiguration(stages = stages, dryRun = dryRun))
        }
    }

    private fun pendingStages(report: BatchRunReport): List<StageId> =
        report.stageResults.filter { it.totalActionable() > 0 }.map { it.stageId }

    private fun errorsOf(report: BatchRunReport): List<String> = report.warnings +
        report.stageResults.flatMap { stage -> stage.perUserMetrics.flatMap { it.errorSamples } }
}
