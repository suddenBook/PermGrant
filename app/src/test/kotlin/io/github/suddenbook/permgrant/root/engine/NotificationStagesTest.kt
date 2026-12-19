package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stage 3 (Notifications) and Stage 4 (Notification Listener & DND Policy Access).
 */
class NotificationStagesTest {
    @Test
    fun enablesNotificationsForEligibleAppsAndSkipsSdk33NonDeclaringApps() {
        val fake = FakeDeviceGateways()
        val declApp = InstalledAppDescriptor(
            packageName = "com.example.chat",
            userId = 0,
            uid = 10300,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = listOf(PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS),
        )
        val legacyApp = InstalledAppDescriptor(
            packageName = "com.example.legacy",
            userId = 0,
            uid = 10301,
            isSystemApp = false,
            targetSdkVersion = 31,
            requestedPermissions = emptyList(),
        )
        val overlayApp = InstalledAppDescriptor(
            packageName = "com.example.fontpack",
            userId = 0,
            uid = 10302,
            isSystemApp = true,
            targetSdkVersion = 36,
            requestedPermissions = emptyList(),
        )
        fake.packagesByUser[0] = mutableListOf(declApp, legacyApp, overlayApp)

        val stage = NotificationStage(fake, fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(declApp, legacyApp, overlayApp)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        val metrics = result.perUserMetrics.single()
        assertEquals(2, metrics.actionableCount)
        assertEquals(1, metrics.expectedSkippedCount)
        assertEquals(0, metrics.failedCount)
        assertTrue(fake.areNotificationsEnabledForPackage(declApp.packageName, declApp.uid))
        assertTrue(fake.areNotificationsEnabledForPackage(legacyApp.packageName, legacyApp.uid))
        assertFalse(fake.areNotificationsEnabledForPackage(overlayApp.packageName, overlayApp.uid))
    }

    @Test
    fun grantsNotificationListenersSensitiveNotifsAndDndPolicyAccess() {
        val fake = FakeDeviceGateways()
        val listenerApp = InstalledAppDescriptor(
            packageName = "com.example.wearable",
            userId = 0,
            uid = 10310,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = listOf(PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY),
        )
        val listenerComponent = ServiceComponentDescriptor(
            packageName = "com.example.wearable",
            className = "com.example.wearable.WearNotificationListener",
        )
        fake.packagesByUser[0] = mutableListOf(listenerApp)
        fake.listenerServicesByUser[0] = listOf(listenerComponent)

        val stage = NotificationAccessStage(fake, fake, fake)
        val ctx = StageExecutionContext(
            config = RunConfiguration(dryRun = false),
            userIds = listOf(0),
            packagesByUser = mapOf(0 to listOf(listenerApp)),
            appOpsCatalog = fake.appOpsCatalog,
        )

        val result = stage.execute(ctx) { _, _, _ -> }
        val metrics = result.perUserMetrics.single()
        // Listener + RECEIVE_SENSITIVE_NOTIFICATIONS + DND_POLICY_ACCESS = 3 actionable items
        assertEquals(3, metrics.actionableCount)
        assertEquals(0, metrics.failedCount)
        assertTrue(listenerComponent in fake.getEnabledNotificationListeners(0))
        assertEquals(true, fake.readNotificationPolicyAccess().isGranted(listenerApp.packageName, 0))
        assertEquals(
            PermissionFlagConstants.MODE_ALLOWED,
            fake.checkOperation(148, listenerApp.uid, listenerApp.packageName),
        )
    }
}
