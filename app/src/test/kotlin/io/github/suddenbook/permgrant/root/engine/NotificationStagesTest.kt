package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stage 3 (Notifications) and Stage 4 (Notification Listener & DND Policy Access): what they change,
 * and that each change is counted from what the platform reports afterwards.
 */
class NotificationStagesTest {
    @Test
    fun enablesNotificationsForEligibleAppsAndSkipsSdk33NonDeclaringApps() {
        val fake = FakeDeviceGateways()
        val declApp = app("com.example.chat", 10300, PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS)
        val legacyApp = app("com.example.legacy", 10301, targetSdk = 31)
        val overlayApp = app("com.example.fontpack", 10302)
        fake.packagesByUser[0] = mutableListOf(declApp, legacyApp, overlayApp)

        val metrics = runNotificationStage(fake, dryRun = false)
        assertEquals(2, metrics.actionableCount)
        assertEquals(1, metrics.expectedSkippedCount)
        assertEquals(0, metrics.failedCount)
        assertTrue(fake.areNotificationsEnabledForPackage(declApp.packageName, declApp.uid))
        assertTrue(fake.areNotificationsEnabledForPackage(legacyApp.packageName, legacyApp.uid))
        assertFalse(fake.areNotificationsEnabledForPackage(overlayApp.packageName, overlayApp.uid))
    }

    @Test
    fun leavesAppsAloneWhoseNotificationsAreHidden() {
        val fake = FakeDeviceGateways()
        val asking = app("com.example.bank", 10300, PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS)
        val legacy = app("com.example.diary", 10301, targetSdk = 31)
        fake.packagesByUser[0] = listOf(asking, legacy).mapTo(ArrayList()) { it.copy(hasHiddenNotifications = true) }

        for (dryRun in listOf(true, false)) {
            val metrics = runNotificationStage(fake, dryRun)
            assertEquals(mapOf(NotificationStage.HIDDEN_KEY to 2), metrics.breakdownByKey)
            assertEquals(2, statusCount(metrics))
        }
        assertEquals(emptyList<String>(), fake.mutatingCalls)
    }

    @Test
    fun givesEveryPackageExactlyOneStatusAndNeverWritesThePostNotificationOp() {
        val fake = FakeDeviceGateways()
        val enabledEligible = app("com.example.enabled", 10300, PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS)
        val disabledEligible = app("com.example.disabled", 10301, PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS)
        val stuckEligible = app("com.example.stuck", 10302, targetSdk = 30)
        val enabledIneligible = app("com.example.silent.on", 10303)
        val disabledIneligible = app("com.example.silent.off", 10304)
        val unreadable = app("com.example.unreadable", 10305, PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS)
        val packages = listOf(
            enabledEligible,
            disabledEligible,
            stuckEligible,
            enabledIneligible,
            disabledIneligible,
            unreadable,
        )
        fake.packagesByUser[0] = packages.toMutableList()
        fake.notificationsEnabled[Pair(enabledEligible.uid, enabledEligible.packageName)] = true
        fake.notificationsEnabled[Pair(enabledIneligible.uid, enabledIneligible.packageName)] = true
        fake.notificationToggleIgnored.add(stuckEligible.packageName)
        fake.failCalls("areNotificationsEnabledForPackage(com.example.unreadable")
        // The op mirrors the permission and reads as blocked for every package here; that must not matter.
        packages.forEach { fake.uidOpModes[Pair(11, it.uid)] = PermissionFlagConstants.MODE_IGNORED }

        val audit = runNotificationStage(fake, dryRun = true)
        assertEquals(2, audit.alreadyCleanCount)
        assertEquals(2, audit.actionableCount)
        assertEquals(1, audit.expectedSkippedCount)
        assertEquals(1, audit.failedCount)
        assertEquals(packages.size, statusCount(audit))
        assertTrue(fake.mutatingCalls.isEmpty())

        val grant = runNotificationStage(fake, dryRun = false)
        assertEquals(2, grant.alreadyCleanCount)
        assertEquals(1, grant.actionableCount)
        assertEquals(1, grant.expectedSkippedCount)
        assertEquals(2, grant.failedCount)
        assertEquals(packages.size, statusCount(grant))
        assertEquals(
            listOf(
                "com.example.stuck -> still disabled after enabling (targetSdk=30)",
                "com.example.unreadable -> IllegalStateException: simulated failure",
            ),
            grant.errorSamples,
        )
        assertEquals(
            listOf(
                "setNotificationsEnabledForPackage(com.example.disabled, 10301, true)",
                "setNotificationsEnabledForPackage(com.example.stuck, 10302, true)",
            ),
            fake.mutatingCalls,
        )
        assertTrue(fake.calls.none { it.startsWith("checkOperation") })
    }

    @Test
    fun grantsNotificationListenersSensitiveNotifsAndDndPolicyAccess() {
        val fake = FakeDeviceGateways()
        val listenerApp = app(
            "com.example.wearable",
            10310,
            PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY,
        )
        val listenerComponent = ServiceComponentDescriptor(
            packageName = "com.example.wearable",
            className = "com.example.wearable.WearNotificationListener",
        )
        fake.packagesByUser[0] = mutableListOf(listenerApp)
        fake.listenerServicesByUser[0] = listOf(listenerComponent)

        val metrics = runAccessStage(fake, dryRun = false).perUserMetrics.single()
        // Listener + RECEIVE_SENSITIVE_NOTIFICATIONS + DND_POLICY_ACCESS = 3 actionable items
        assertEquals(3, metrics.actionableCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(
            mapOf(
                NotificationAccessStage.LISTENER_KEY to 1,
                NotificationAccessStage.RECEIVE_SENSITIVE_KEY to 1,
                NotificationAccessStage.DND_KEY to 1,
            ),
            metrics.breakdownByKey,
        )
        assertTrue(listenerComponent in fake.getEnabledNotificationListeners(0))
        assertEquals(true, fake.readNotificationPolicyAccess().isGranted(listenerApp.packageName, 0))
        assertEquals(
            PermissionFlagConstants.MODE_ALLOWED,
            fake.checkOperation(148, listenerApp.uid, listenerApp.packageName),
        )
    }

    @Test
    fun countsAListenerGrantFromTheEnabledSetReadBackOncePerUser() {
        val fake = FakeDeviceGateways()
        val honoured = app("com.example.honoured", 10311)
        val ignored = app("com.example.ignored", 10312)
        val already = app("com.example.already", 10313)
        val outOfScope = ServiceComponentDescriptor("com.example.elsewhere", "com.example.elsewhere.Listener")
        val honouredListeners = listOf(
            ServiceComponentDescriptor(honoured.packageName, "com.example.honoured.First"),
            ServiceComponentDescriptor(honoured.packageName, "com.example.honoured.Second"),
        )
        val ignoredListener = ServiceComponentDescriptor(ignored.packageName, "com.example.ignored.Listener")
        val alreadyListener = ServiceComponentDescriptor(already.packageName, "com.example.already.Listener")
        fake.packagesByUser[0] = mutableListOf(honoured, ignored, already)
        fake.listenerServicesByUser[0] = honouredListeners + ignoredListener + alreadyListener + outOfScope
        fake.enabledListenersByUser[0] = mutableSetOf(alreadyListener)
        fake.listenerGrantIgnored.add(ignoredListener)

        val audit = runAccessStage(fake, dryRun = true).perUserMetrics.single()
        assertEquals(3, audit.breakdownByKey[NotificationAccessStage.LISTENER_KEY])
        // In an audit a pending listener counts as enabled for the sensitive-notification op: one per owner.
        assertEquals(3, audit.breakdownByKey[NotificationAccessStage.RECEIVE_SENSITIVE_KEY])
        assertEquals(1, audit.alreadyCleanCount)
        assertTrue(fake.mutatingCalls.isEmpty())

        fake.calls.clear()
        val grant = runAccessStage(fake, dryRun = false).perUserMetrics.single()
        assertEquals(2, grant.breakdownByKey[NotificationAccessStage.LISTENER_KEY])
        assertEquals(1, grant.failedCount)
        assertEquals(
            listOf("com.example.ignored/com.example.ignored.Listener -> still not enabled after the grant"),
            grant.errorSamples,
        )
        // Only owners of a listener that is enabled now get the op, once per package.
        assertEquals(2, grant.breakdownByKey[NotificationAccessStage.RECEIVE_SENSITIVE_KEY])
        val sensitiveModes = listOf(honoured, already, ignored).map { owner ->
            fake.checkOperationRaw(148, owner.uid, owner.packageName)
        }
        assertEquals(
            listOf(
                PermissionFlagConstants.MODE_ALLOWED,
                PermissionFlagConstants.MODE_ALLOWED,
                PermissionFlagConstants.MODE_IGNORED,
            ),
            sensitiveModes,
        )
        assertFalse(fake.mutatingCalls.any { it.contains("com.example.elsewhere") })
        // One read before the grants and one after them, however many listeners were granted.
        assertEquals(2, fake.calls.count { it == "getEnabledNotificationListeners(0)" })
        assertEquals(3, grant.packagesEvaluated)
    }

    @Test
    fun countsFailedListenerQueriesInsteadOfTreatingThemAsNoListeners() {
        val listener = ServiceComponentDescriptor("com.example.wearable", "com.example.wearable.Listener")
        for (failingQuery in listOf("queryNotificationListenerServices(", "getEnabledNotificationListeners(")) {
            val fake = FakeDeviceGateways()
            fake.packagesByUser[0] = mutableListOf(app("com.example.wearable", 10310))
            fake.listenerServicesByUser[0] = listOf(listener)
            fake.failCalls(failingQuery)

            val metrics = runAccessStage(fake, dryRun = false).perUserMetrics.single()

            assertEquals(1, metrics.failedCount)
            assertEquals(0, metrics.actionableCount + metrics.alreadyCleanCount)
            assertTrue(metrics.errorSamples.single().startsWith("user 0 ("))
            assertTrue(fake.mutatingCalls.isEmpty())
        }
    }

    @Test
    fun failsEveryListenerGrantThatCannotBeVerified() {
        val fake = FakeDeviceGateways()
        val owner = app("com.example.wearable", 10310)
        val listener = ServiceComponentDescriptor(owner.packageName, "com.example.wearable.Listener")
        fake.packagesByUser[0] = mutableListOf(owner)
        fake.listenerServicesByUser[0] = listOf(listener)
        var reads = 0
        fake.failCalls("getEnabledNotificationListeners(") {
            if (++reads >= 2) IllegalStateException("read-back failed") else null
        }

        val metrics = runAccessStage(fake, dryRun = false).perUserMetrics.single()

        assertEquals(0, metrics.actionableCount)
        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.wearable/com.example.wearable.Listener (grant not verified) -> " +
                    "IllegalStateException: read-back failed",
            ),
            metrics.errorSamples,
        )
        // An unverified listener earns its owner no sensitive-notification access.
        assertTrue(fake.setModeCalls.isEmpty())
    }

    @Test
    fun repeatsTheGrantOfOneApprovedListenerPerUserSoThatThePlatformConnectsThemAll() {
        val fake = deviceWithApprovedListeners()

        assertEquals(emptyList<String>(), fake.mutatingCallsOf { runAccessStage(fake, dryRun = false) })
        assertEquals(
            emptyList<String>(),
            fake.mutatingCallsOf { runAccessStage(fake, dryRun = true, reconnectsListeners = true) },
        )

        var result: StageExecutionResult? = null
        assertEquals(
            // The user excluded the app whose listener the platform names first.
            listOf(
                "setNotificationListenerAccessGranted(com.example.watch/com.example.watch.Listener, 0, true)",
                "setNotificationListenerAccessGranted(com.example.watch/com.example.watch.Listener, 10, true)",
            ),
            fake.mutatingCallsOf { result = runAccessStage(fake, dryRun = false, reconnectsListeners = true) },
        )
        // Two listeners and the op of their two owners were in place before, and that is all there is to count.
        for (user in checkNotNull(result).perUserMetrics) {
            assertEquals(4, user.alreadyCleanCount)
            assertEquals(4, statusCount(user))
        }
    }

    @Test
    fun countsAReconnectThatFailsAndAttemptsNoneAfterACancel() {
        val failing = deviceWithApprovedListeners()
        failing.failCalls("setNotificationListenerAccessGranted(") { SecurityException("no") }
        val metrics = runAccessStage(failing, dryRun = false, reconnectsListeners = true).perUserMetrics.first()
        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf("com.example.watch/com.example.watch.Listener (reconnect) -> SecurityException: no"),
            metrics.errorSamples,
        )

        val cancelled = deviceWithApprovedListeners()
        val afterTheFirstRead = RunCancellation { cancelled.calls.any { it.startsWith("getEnabledNotification") } }
        NotificationAccessStage(cancelled, cancelled, reconnectsListeners = true).execute(
            cancelled.stageContext(RunConfiguration(dryRun = false), cancellation = afterTheFirstRead),
        ) { _, _, _ -> }
        assertEquals(emptyList<String>(), cancelled.mutatingCalls)
    }

    @Test
    fun keepsTheSensitiveNotificationOpAwayFromCoreUids() {
        val fake = FakeDeviceGateways()
        val systemOwner = app("com.android.systemlistener", 1000)
        val listener = ServiceComponentDescriptor(systemOwner.packageName, "com.android.systemlistener.Listener")
        fake.packagesByUser[0] = mutableListOf(systemOwner)
        fake.listenerServicesByUser[0] = listOf(listener)
        fake.enabledListenersByUser[0] = mutableSetOf(listener)

        val metrics = runAccessStage(fake, dryRun = false).perUserMetrics.single()

        assertEquals(1, metrics.alreadyCleanCount)
        assertNull(metrics.breakdownByKey[NotificationAccessStage.RECEIVE_SENSITIVE_KEY])
        assertTrue(fake.calls.none { it.startsWith("checkOperation") })
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun auditsDndAccessPerUserFromOneReadAndSkipsWhatThePlatformHides() {
        val fake = dndDevice()

        val result = runAccessStage(fake, dryRun = true)

        val owner = result.perUserMetrics.single { it.userId == 0 }
        assertEquals(1, owner.alreadyCleanCount)
        assertEquals(1, owner.breakdownByKey[NotificationAccessStage.DND_KEY])
        assertEquals(1, owner.actionableCount)

        val hidden = result.perUserMetrics.single { it.userId == 10 }
        assertEquals(2, hidden.expectedSkippedCount)
        assertEquals(2, hidden.breakdownByKey[NotificationAccessStage.DND_UNVERIFIABLE_KEY])
        assertEquals(0, hidden.actionableCount + hidden.alreadyCleanCount + hidden.failedCount)

        assertEquals(1, fake.calls.count { it == "readNotificationPolicyAccess()" })
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun grantsDndAccessAndCountsItFromTheListReadBackOncePerUser() {
        val fake = dndDevice()
        fake.dndGrantIgnored.add("com.example.dnd.refused")
        fake.packagesByUser.getValue(0).add(
            app("com.example.dnd.refused", 10323, PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY),
        )

        val result = runAccessStage(fake, dryRun = false)

        val owner = result.perUserMetrics.single { it.userId == 0 }
        assertEquals(1, owner.alreadyCleanCount)
        assertEquals(1, owner.breakdownByKey[NotificationAccessStage.DND_KEY])
        assertEquals(1, owner.failedCount)
        assertEquals(
            listOf("com.example.dnd.refused (DND) -> access still not granted after the change"),
            owner.errorSamples,
        )

        val hidden = result.perUserMetrics.single { it.userId == 10 }
        assertEquals(2, hidden.breakdownByKey[NotificationAccessStage.DND_UNVERIFIED_KEY])
        assertEquals(2, hidden.actionableCount)
        assertEquals(0, hidden.failedCount + hidden.expectedSkippedCount)

        // The approved package is left alone; everything else is set exactly once.
        assertEquals(
            listOf(
                "setNotificationPolicyAccessGranted(com.example.dnd.pending, 0, true)",
                "setNotificationPolicyAccessGranted(com.example.dnd.refused, 0, true)",
                "setNotificationPolicyAccessGranted(com.example.dnd.approved, 10, true)",
                "setNotificationPolicyAccessGranted(com.example.dnd.pending, 10, true)",
            ),
            fake.mutatingCalls,
        )
        // One read for the run, plus one after each user's changes.
        assertEquals(3, fake.calls.count { it == "readNotificationPolicyAccess()" })
    }

    @Test
    fun countsAFailedDndStateReadAndLeavesDndAccessAloneInsteadOfTreatingItAsHidden() {
        val fake = dndDevice()
        fake.failCalls("readNotificationPolicyAccess(")

        for (dryRun in listOf(true, false)) {
            val result = runAccessStage(fake, dryRun)
            for (user in result.perUserMetrics) {
                assertEquals(1, user.failedCount)
                assertEquals(
                    listOf("user ${user.userId} (DND access) -> IllegalStateException: simulated failure"),
                    user.errorSamples,
                )
                assertTrue(user.breakdownByKey.isEmpty())
                assertEquals(0, user.actionableCount + user.alreadyCleanCount + user.expectedSkippedCount)
            }
        }
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun failsEveryDndGrantWhoseReadBackFails() {
        val fake = dndDevice()
        var reads = 0
        fake.failCalls("readNotificationPolicyAccess(") {
            if (++reads >= 2) IllegalStateException("read-back failed") else null
        }

        val result = runAccessStage(fake, dryRun = false)

        val owner = result.perUserMetrics.single { it.userId == 0 }
        assertEquals(1, owner.alreadyCleanCount)
        assertEquals(0, owner.actionableCount)
        assertEquals(
            listOf("com.example.dnd.pending (DND) (grant not verified) -> IllegalStateException: read-back failed"),
            owner.errorSamples,
        )
        // The hidden user is judged from the one read that worked, and its grants cannot be verified either.
        val hidden = result.perUserMetrics.single { it.userId == 10 }
        assertEquals(2, hidden.failedCount)
        assertEquals(0, hidden.actionableCount)
        assertTrue(result.perUserMetrics.all { it.breakdownByKey.isEmpty() })
    }

    @Test
    fun countsADndQueryThePlatformFailsToAnswerAndDoesNotGrantBlindly() {
        val fake = dndDevice()
        fake.dndQueryFailing.add("com.example.dnd.pending")

        for (dryRun in listOf(true, false)) {
            val owner = runAccessStage(fake, dryRun).perUserMetrics.single { it.userId == 0 }
            assertEquals(1, owner.alreadyCleanCount)
            assertEquals(1, owner.failedCount)
            assertEquals(
                listOf(
                    "com.example.dnd.pending (DND) -> IllegalStateException: no backend answers for " +
                        "com.example.dnd.pending",
                ),
                owner.errorSamples,
            )
        }
        assertTrue(fake.mutatingCalls.none { it.contains("com.example.dnd.pending") })
    }

    /** Two users with the same three approved listeners, of which the first belongs to an app out of scope. */
    private fun deviceWithApprovedListeners(): FakeDeviceGateways {
        val fake = FakeDeviceGateways()
        val listeners = listOf("com.example.excluded", "com.example.watch", "com.example.car")
            .map { packageName -> ServiceComponentDescriptor(packageName, "$packageName.Listener") }
        for (userId in listOf(0, 10)) {
            fake.listenerServicesByUser[userId] = listeners
            fake.enabledListenersByUser[userId] = listeners.toMutableSet()
            fake.packagesByUser[userId] = listeners.drop(1).mapIndexedTo(ArrayList()) { index, listener ->
                app(listener.packageName, userId * 100_000 + 10330 + index, userId = userId)
            }
            for (owner in fake.packagesByUser.getValue(userId)) {
                fake.pkgOpModes[Triple(148, owner.uid, owner.packageName)] = PermissionFlagConstants.MODE_ALLOWED
            }
        }
        return fake
    }

    private fun FakeDeviceGateways.mutatingCallsOf(run: () -> Unit): List<String> {
        mutatingCalls.clear()
        run()
        return mutatingCalls.toList()
    }

    private fun dndDevice(): FakeDeviceGateways {
        val fake = FakeDeviceGateways()
        for (userId in listOf(0, 10)) {
            fake.packagesByUser[userId] = mutableListOf(
                app(
                    "com.example.dnd.approved",
                    userId * 100_000 + 10320,
                    PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY,
                    userId = userId,
                ),
                app(
                    "com.example.dnd.pending",
                    userId * 100_000 + 10321,
                    PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY,
                    userId = userId,
                ),
                app("com.example.no.dnd", userId * 100_000 + 10322, userId = userId),
            )
            fake.dndGrantedByUser[Pair(userId, "com.example.dnd.approved")] = true
        }
        fake.dndUnverifiableUsers.add(10)
        return fake
    }

    private fun app(
        packageName: String,
        uid: Int,
        vararg permissions: String,
        targetSdk: Int = 36,
        userId: Int = 0,
    ) = InstalledAppDescriptor(
        packageName = packageName,
        userId = userId,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = targetSdk,
        requestedPermissions = permissions.toList(),
    )

    private fun statusCount(metrics: StageUserMetrics): Int =
        metrics.alreadyCleanCount + metrics.actionableCount + metrics.expectedSkippedCount + metrics.failedCount

    private fun runNotificationStage(fake: FakeDeviceGateways, dryRun: Boolean): StageUserMetrics =
        NotificationStage(fake)
            .execute(fake.stageContext(RunConfiguration(dryRun = dryRun))) { _, _, _ -> }
            .perUserMetrics
            .single()

    private fun runAccessStage(
        fake: FakeDeviceGateways,
        dryRun: Boolean,
        reconnectsListeners: Boolean = false,
    ): StageExecutionResult = NotificationAccessStage(fake, fake, reconnectsListeners)
        .execute(fake.stageContext(RunConfiguration(dryRun = dryRun))) { _, _, _ -> }
}
