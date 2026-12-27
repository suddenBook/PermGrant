package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageUserMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Stage 1 runtime permission ordering, restricted allowlisting, flag cleanup, and dry-run parity, and
 * that grants the platform ignores are reported as what they are instead of as successes.
 */
class RuntimePermissionStageTest {
    @Test
    fun grantsInOrderAllowlistsRestrictedAndClearsBlockingFlags() {
        val fake = FakeDeviceGateways()
        val app = app(
            fake,
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.READ_SMS",
            "android.permission.INTERNET",
        )
        fake.permissionFlags[Triple(0, app.packageName, "android.permission.READ_MEDIA_IMAGES")] =
            PermissionFlagConstants.FLAG_PERMISSION_REVOKE_WHEN_REQUESTED or
                PermissionFlagConstants.FLAG_PERMISSION_AUTO_REVOKED

        // Dry run must detect all 5 dangerous permissions without mutating anything.
        val audit = runStage(fake, dryRun = true)
        assertEquals(5, audit.actionableCount)
        assertEquals(1, audit.flagsClearedCount)
        assertTrue(fake.grantedPermissions.isEmpty())
        assertTrue(fake.mutatingCalls.isEmpty())

        // Real run must grant in exact priority order, allowlist READ_SMS, and strip blocking flags.
        val metrics = runStage(fake, dryRun = false)
        assertEquals(5, metrics.actionableCount)
        assertEquals(1, metrics.allowlistedCount)
        assertEquals(1, metrics.flagsClearedCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(0, fake.getPermissionFlags(app.packageName, "android.permission.READ_MEDIA_IMAGES", 0))

        val order = fake.grantCallOrder
        assertEquals(5, order.size)
        assertTrue(
            order.indexOf("${app.packageName}:android.permission.READ_MEDIA_VISUAL_USER_SELECTED") <
                order.indexOf("${app.packageName}:android.permission.READ_MEDIA_IMAGES"),
        )
        assertTrue(
            order.indexOf("${app.packageName}:android.permission.ACCESS_FINE_LOCATION") <
                order.indexOf("${app.packageName}:android.permission.ACCESS_BACKGROUND_LOCATION"),
        )

        // A second pass finds nothing left to do.
        fake.mutatingCalls.clear()
        val again = runStage(fake, dryRun = false)
        assertEquals(0, again.actionableCount)
        assertEquals(5, again.alreadyCleanCount)
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun treatsAlreadyGrantedSystemFixedPermissionAsCleanEvenWithTransientFlags() {
        val fake = FakeDeviceGateways()
        val app = app(fake, "android.permission.CAMERA")
        fake.grantedPermissions.add(Triple(0, app.packageName, "android.permission.CAMERA"))
        fake.permissionFlags[Triple(0, app.packageName, "android.permission.CAMERA")] =
            PermissionFlagConstants.FLAG_PERMISSION_SYSTEM_FIXED or
                PermissionFlagConstants.FLAG_PERMISSION_REVOKE_WHEN_REQUESTED

        for (dryRun in listOf(true, false)) {
            val metrics = runStage(fake, dryRun)
            assertEquals(0, metrics.actionableCount)
            assertEquals(1, metrics.alreadyCleanCount)
        }
        assertTrue(fake.mutatingCalls.isEmpty())
    }

    @Test
    fun skipsUngrantedFixedPermissionsWithoutAttemptingAGrantOrAFlagChange() {
        val fake = FakeDeviceGateways()
        val app = app(fake, "android.permission.CAMERA", "android.permission.ACCESS_FINE_LOCATION")
        fake.permissionFlags[Triple(0, app.packageName, "android.permission.CAMERA")] =
            PermissionFlagConstants.FLAG_PERMISSION_SYSTEM_FIXED or PermissionFlagConstants.FLAG_PERMISSION_USER_FIXED
        fake.permissionFlags[Triple(0, app.packageName, "android.permission.ACCESS_FINE_LOCATION")] =
            PermissionFlagConstants.FLAG_PERMISSION_POLICY_FIXED or
                PermissionFlagConstants.FLAG_PERMISSION_REVOKED_COMPAT

        for (dryRun in listOf(true, false)) {
            val metrics = runStage(fake, dryRun)
            assertEquals(2, metrics.expectedSkippedCount)
            assertEquals(1, metrics.breakdownByKey[RuntimePermissionStage.SYSTEM_FIXED_KEY])
            assertEquals(1, metrics.breakdownByKey[RuntimePermissionStage.POLICY_FIXED_KEY])
            assertEquals(0, metrics.actionableCount + metrics.alreadyCleanCount + metrics.failedCount)
        }
        assertTrue(fake.mutatingCalls.isEmpty())
        assertTrue(fake.grantedPermissions.isEmpty())
    }

    @Test
    fun leavesOnlyThePermissionToPostAloneWhenTheNotificationsOfAnAppAreHidden() {
        val fake = FakeDeviceGateways()
        val app = app(fake, PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS, "android.permission.CAMERA")
        fake.packagesByUser[0] = mutableListOf(app.copy(hasHiddenNotifications = true))

        for (dryRun in listOf(true, false)) {
            val metrics = runStage(fake, dryRun)
            assertEquals(mapOf(NotificationStage.HIDDEN_KEY to 1), metrics.breakdownByKey)
            assertEquals(1, metrics.actionableCount)
        }
        assertEquals(setOf(Triple(0, app.packageName, "android.permission.CAMERA")), fake.grantedPermissions)
    }

    @Test
    fun allowlistsARestrictedPermissionBeforeItsFirstGrantWhenTheFlagsRevealTheRestriction() {
        val fake = FakeDeviceGateways()
        val app = app(fake, "android.permission.READ_SMS")

        val metrics = runStage(fake, dryRun = false)

        assertEquals(1, metrics.actionableCount)
        assertEquals(1, metrics.allowlistedCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(
            listOf(
                "addAllowlistedRestrictedPermission(com.example.full, android.permission.READ_SMS, 1, 0)",
                "grantRuntimePermission(com.example.full, android.permission.READ_SMS, 0)",
            ),
            fake.mutatingCalls,
        )
        assertTrue(Triple(0, app.packageName, "android.permission.READ_SMS") in fake.grantedPermissions)
    }

    @Test
    fun allowlistsAndGrantsOnceMoreWhenAGrantSilentlyHadNoEffect() {
        val fake = FakeDeviceGateways()
        val app = app(fake, "android.permission.READ_SMS")
        fake.reportsAppliedRestrictions = false

        val metrics = runStage(fake, dryRun = false)

        assertEquals(1, metrics.actionableCount)
        assertEquals(1, metrics.allowlistedCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(
            listOf(
                "grantRuntimePermission(com.example.full, android.permission.READ_SMS, 0)",
                "addAllowlistedRestrictedPermission(com.example.full, android.permission.READ_SMS, 1, 0)",
                "grantRuntimePermission(com.example.full, android.permission.READ_SMS, 0)",
            ),
            fake.mutatingCalls,
        )
        assertTrue(Triple(0, app.packageName, "android.permission.READ_SMS") in fake.grantedPermissions)
    }

    @Test
    fun fallsBackToTheInstallerAllowlistWhenTheSystemAllowlistRefuses() {
        val fake = FakeDeviceGateways()
        app(fake, "android.permission.READ_SMS")
        fake.failCalls("addAllowlistedRestrictedPermission(com.example.full, android.permission.READ_SMS, 1") {
            SecurityException("system allowlist is off limits")
        }

        val metrics = runStage(fake, dryRun = false)

        assertEquals(1, metrics.actionableCount)
        assertEquals(1, metrics.allowlistedCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(
            listOf(
                "addAllowlistedRestrictedPermission(com.example.full, android.permission.READ_SMS, 1, 0)",
                "addAllowlistedRestrictedPermission(com.example.full, android.permission.READ_SMS, 2, 0)",
                "grantRuntimePermission(com.example.full, android.permission.READ_SMS, 0)",
            ),
            fake.mutatingCalls,
        )
    }

    @Test
    fun countsAGrantThatDoesNotStickAsAFailureInsteadOfASuccess() {
        val fake = FakeDeviceGateways()
        val app = app(fake, "android.permission.CAMERA")
        fake.ungrantablePermissions.add("android.permission.CAMERA")

        val metrics = runStage(fake, dryRun = false)

        assertEquals(0, metrics.actionableCount)
        assertEquals(0, metrics.allowlistedCount)
        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.full | android.permission.CAMERA -> grant had no effect " +
                    "(the permission was allowlisted and stays so)",
            ),
            metrics.errorSamples,
        )
        assertFalse(Triple(0, app.packageName, "android.permission.CAMERA") in fake.grantedPermissions)
        // One grant, one allowlisting attempt, one more grant, and nothing after that.
        assertEquals(2, fake.mutatingCalls.count { it.startsWith("grantRuntimePermission(") })
        assertEquals(1, fake.mutatingCalls.count { it.startsWith("addAllowlistedRestrictedPermission(") })
    }

    @Test
    fun reportsWhyAGrantFailedWhenThePlatformThrows() {
        val fake = FakeDeviceGateways()
        app(fake, "android.permission.CAMERA")
        fake.failCalls("grantRuntimePermission(") { SecurityException("package did not request it") }

        val metrics = runStage(fake, dryRun = false)

        assertEquals(1, metrics.failedCount)
        assertEquals(
            listOf(
                "com.example.full | android.permission.CAMERA -> grant had no effect " +
                    "(grant: SecurityException: package did not request it; " +
                    "the permission was allowlisted and stays so)",
            ),
            metrics.errorSamples,
        )
    }

    @Test
    fun countsFailedStateReadsInsteadOfAssumingUngrantedOrFlagless() {
        val unreadableGrantState = FakeDeviceGateways()
        app(unreadableGrantState, "android.permission.CAMERA")
        unreadableGrantState.failCalls("checkPermission(")
        val grantStateMetrics = runStage(unreadableGrantState, dryRun = false)
        assertEquals(1, grantStateMetrics.failedCount)
        assertEquals(0, grantStateMetrics.actionableCount)
        assertTrue(unreadableGrantState.mutatingCalls.isEmpty())

        val unreadableFlags = FakeDeviceGateways()
        app(unreadableFlags, "android.permission.CAMERA")
        unreadableFlags.failCalls("getPermissionFlags(")
        val flagMetrics = runStage(unreadableFlags, dryRun = false)
        assertEquals(1, flagMetrics.failedCount)
        assertEquals(0, flagMetrics.actionableCount)
        assertTrue(unreadableFlags.mutatingCalls.isEmpty())

        val unreadableProtection = FakeDeviceGateways()
        app(unreadableProtection, "android.permission.CAMERA", "android.permission.INTERNET")
        unreadableProtection.failCalls("isDangerousPermission(android.permission.CAMERA")
        val protectionMetrics = runStage(unreadableProtection, dryRun = false)
        assertEquals(1, protectionMetrics.failedCount)
        assertEquals(
            listOf("com.example.full | android.permission.CAMERA -> IllegalStateException: simulated failure"),
            protectionMetrics.errorSamples,
        )
        assertTrue(unreadableProtection.mutatingCalls.isEmpty())
    }

    @Test
    fun clearsBlockingFlagsOfAGrantedPermissionAndVerifiesThatTheyAreGone() {
        val fake = FakeDeviceGateways()
        val app = app(fake, "android.permission.CAMERA")
        val key = Triple(0, app.packageName, "android.permission.CAMERA")
        fake.grantedPermissions.add(key)
        fake.permissionFlags[key] = PermissionFlagConstants.FLAG_PERMISSION_USER_FIXED or USER_SET_FLAG

        val metrics = runStage(fake, dryRun = false)

        assertEquals(1, metrics.actionableCount)
        assertEquals(1, metrics.flagsClearedCount)
        assertEquals(0, metrics.failedCount)
        assertEquals(USER_SET_FLAG, fake.permissionFlags[key])
        assertEquals(
            listOf("updatePermissionFlags(com.example.full, android.permission.CAMERA, 2, 0, 0)"),
            fake.mutatingCalls,
        )
    }

    @Test
    fun countsFlagsThatStaySetAfterClearingAsAFailure() {
        val refusing = FakeDeviceGateways()
        val app = app(refusing, "android.permission.CAMERA")
        val key = Triple(0, app.packageName, "android.permission.CAMERA")
        refusing.grantedPermissions.add(key)
        refusing.permissionFlags[key] = PermissionFlagConstants.FLAG_PERMISSION_ONE_TIME
        refusing.failCalls("updatePermissionFlags(") { SecurityException("flags are locked") }

        val refused = runStage(refusing, dryRun = false)
        assertEquals(0, refused.actionableCount)
        assertEquals(0, refused.flagsClearedCount)
        assertEquals(1, refused.failedCount)
        assertEquals(
            listOf("com.example.full | android.permission.CAMERA -> SecurityException: flags are locked"),
            refused.errorSamples,
        )

        val ignoring = FakeDeviceGateways()
        app(ignoring, "android.permission.CAMERA")
        ignoring.grantedPermissions.add(key)
        ignoring.permissionFlags[key] = PermissionFlagConstants.FLAG_PERMISSION_ONE_TIME
        ignoring.ignoresPermissionFlagUpdates = true

        val ignored = runStage(ignoring, dryRun = false)
        assertEquals(0, ignored.actionableCount)
        assertEquals(0, ignored.flagsClearedCount)
        assertEquals(1, ignored.failedCount)
        assertEquals(
            listOf("com.example.full | android.permission.CAMERA -> flags 0x10000 stayed set after clearing them"),
            ignored.errorSamples,
        )
    }

    @Test
    fun opensTheOpThatEnforcesAPermissionAlongWithItAsOneItem() {
        val fake = deviceWithEnforcingOps()
        val app = app(fake, APP_LIST_PERMISSION, "android.permission.CAMERA")
        fake.pkgOpModes[Triple(APP_LIST_OP, app.uid, app.packageName)] = MODE_ASK

        val audit = runHyperOsStage(fake, dryRun = true)
        assertEquals(2, audit.actionableCount)
        assertTrue(fake.mutatingCalls.isEmpty())

        val grant = runHyperOsStage(fake, dryRun = false)
        assertEquals(2, grant.actionableCount)
        assertEquals(0, grant.failedCount)
        assertTrue(Triple(0, app.packageName, APP_LIST_PERMISSION) in fake.grantedPermissions)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, fake.checkOperation(APP_LIST_OP, app.uid, app.packageName))
        assertEquals(2, runHyperOsStage(fake, dryRun = false).alreadyCleanCount)
    }

    @Test
    fun findsAGrantedPermissionThatDoesNothingBecauseItsOpIsClosed() {
        val fake = deviceWithEnforcingOps()
        val app = app(fake, APP_LIST_PERMISSION)
        fake.grantedPermissions.add(Triple(0, app.packageName, APP_LIST_PERMISSION))
        fake.pkgOpModes[Triple(APP_LIST_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        val expected = mapOf(RuntimePermissionStage.ENFORCED_BY_OP_KEY to 1)

        assertEquals(expected, runHyperOsStage(fake, dryRun = true).breakdownByKey)
        assertEquals(expected, runHyperOsStage(fake, dryRun = false).breakdownByKey)
        assertEquals(
            listOf("setMode($APP_LIST_OP, ${app.uid}, ${app.packageName}, 0)"),
            fake.mutatingCalls,
        )
        assertEquals(1, runHyperOsStage(fake, dryRun = false).alreadyCleanCount)
    }

    @Test
    fun doesNotGrantAPermissionWhoseOpStaysClosedOrCannotBeJudged() {
        for (failingCall in listOf("setMode($APP_LIST_OP", "readManifestFlags(")) {
            val fake = deviceWithEnforcingOps()
            val app = app(fake, APP_LIST_PERMISSION)
            fake.pkgOpModes[Triple(APP_LIST_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
            fake.failCalls(failingCall)

            val metrics = runHyperOsStage(fake, dryRun = false)

            assertEquals(failingCall, 1, metrics.failedCount)
            assertEquals(failingCall, 0, metrics.actionableCount)
            // With the permission in hand the app would stop asking and still see nobody but itself.
            assertTrue(failingCall, fake.grantedPermissions.isEmpty())
        }
    }

    @Test
    fun grantsThePermissionAloneWhereTheOpIsDeclinedOrNotAskedFor() {
        val declining = deviceWithEnforcingOps()
        val app = app(declining, APP_LIST_PERMISSION)
        declining.manifestFlags[app.packageName] = setOf("do_not_need_get_installed_apps")

        val core = deviceWithEnforcingOps()
        core.packagesByUser[0] = mutableListOf(app(core, APP_LIST_PERMISSION).copy(uid = 1001))

        for (fake in listOf(declining, core)) {
            val uid = fake.packagesByUser.getValue(0).single().uid
            fake.pkgOpModes[Triple(APP_LIST_OP, uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED

            assertEquals(1, runHyperOsStage(fake, dryRun = false).actionableCount)
            assertTrue(Triple(0, app.packageName, APP_LIST_PERMISSION) in fake.grantedPermissions)
            // HyperOS closes the op of a declining app again, so writing it would make every audit find it anew.
            assertTrue(fake.setModeCalls.isEmpty())
            assertEquals(1, runHyperOsStage(fake, dryRun = true).alreadyCleanCount)
        }
    }

    /** A device on which a permission of HyperOS's own exists together with the op that enforces it. */
    private fun deviceWithEnforcingOps() = FakeDeviceGateways().apply {
        dangerousPermissions += APP_LIST_PERMISSION
        vendorOps[APP_LIST_OP] = PermissionFlagConstants.MODE_ALLOWED
    }

    private fun runHyperOsStage(fake: FakeDeviceGateways, dryRun: Boolean): StageUserMetrics =
        RuntimePermissionStage(fake, fake, HyperOsRuntimePermissions.ENFORCING_OPS)
            .execute(fake.stageContext(RunConfiguration(dryRun = dryRun))) { _, _, _ -> }
            .perUserMetrics
            .single()

    private fun app(fake: FakeDeviceGateways, vararg permissions: String): InstalledAppDescriptor {
        val app = InstalledAppDescriptor(
            packageName = "com.example.full",
            userId = 0,
            uid = 10123,
            isSystemApp = false,
            targetSdkVersion = 36,
            requestedPermissions = permissions.toList(),
        )
        fake.packagesByUser[0] = mutableListOf(app)
        return app
    }

    private fun runStage(fake: FakeDeviceGateways, dryRun: Boolean): StageUserMetrics =
        RuntimePermissionStage(fake, fake)
            .execute(fake.stageContext(RunConfiguration(dryRun = dryRun))) { _, _, _ -> }
            .perUserMetrics
            .single()

    private companion object {
        /** PackageManager.FLAG_PERMISSION_USER_SET, a flag the stage has no reason to touch. */
        const val USER_SET_FLAG = 0x1

        /** HyperOS's permission for the list of installed apps, the op that enforces it and its mode for asking. */
        const val APP_LIST_PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
        const val APP_LIST_OP = 10022
        const val MODE_ASK = 5
    }
}
