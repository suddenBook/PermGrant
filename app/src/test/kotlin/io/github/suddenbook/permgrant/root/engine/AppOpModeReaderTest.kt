package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the per-run mode reader: a batch snapshot may stand in for an ALLOWED answer and for nothing else, the
 * first packages of each user are checked against the platform, and a disagreement ends the use of snapshots.
 */
class AppOpModeReaderTest {
    private val fake = FakeDeviceGateways()

    @Test
    fun answersAllowedFromOneBatchReadPerUidAndPackageWithoutAskingOpByOp() {
        val reader = reader(canaryPackagesPerUser = 0)
        val app = app("com.example.settled", 10_600)
        fake.pkgOpModes[Triple(ALL_FILES_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_ALLOWED

        val modes = listOf(RUN_IN_BACKGROUND_OP, RUN_ANY_IN_BACKGROUND_OP, ALL_FILES_OP).map { reader.read(it, app) }
        val again = reader.read(RUN_IN_BACKGROUND_OP, app)

        assertEquals(List(3) { PermissionFlagConstants.MODE_ALLOWED }, modes)
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, again)
        assertEquals(
            listOf(
                "getUidOpModes(10600, [63,70,92,148])",
                "getPackageOpModes(10600, com.example.settled, [63,70,92,148])",
            ),
            fake.calls,
        )
    }

    @Test
    fun asksThePlatformWheneverTheSnapshotDoesNotShowAllowed() {
        val reader = reader(canaryPackagesPerUser = 0)
        val app = app("com.example.pending", 10_601)

        assertEquals(PermissionFlagConstants.MODE_DEFAULT, reader.read(ALL_FILES_OP, app))
        assertEquals(PermissionFlagConstants.MODE_IGNORED, reader.read(SENSITIVE_NOTIFICATIONS_OP, app))

        assertEquals(
            listOf(
                "checkOperationRaw(92, 10601, com.example.pending)",
                "checkOperationRaw(148, 10601, com.example.pending)",
            ),
            fake.calls.filter { it.startsWith("checkOperationRaw(") },
        )
    }

    @Test
    fun evaluatesTheUidLevelModeBeforeThePackageLevelModeBeforeTheDefault() {
        val reader = reader(canaryPackagesPerUser = 0)
        val app = app("com.example.layered", 10_602)
        // Blocked at uid level although the package level allows it.
        fake.uidOpModes[Pair(RUN_IN_BACKGROUND_OP, app.uid)] = PermissionFlagConstants.MODE_IGNORED
        fake.pkgOpModes[Triple(RUN_IN_BACKGROUND_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_ALLOWED
        // Blocked at package level under an allowing default.
        fake.pkgOpModes[Triple(RUN_ANY_IN_BACKGROUND_OP, app.uid, app.packageName)] =
            PermissionFlagConstants.MODE_ERRORED
        // Allowed at uid level over a blocking package level.
        fake.uidOpModes[Pair(ALL_FILES_OP, app.uid)] = PermissionFlagConstants.MODE_ALLOWED
        fake.pkgOpModes[Triple(ALL_FILES_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_IGNORED
        // Allowed at package level over a blocking default.
        fake.pkgOpModes[Triple(SENSITIVE_NOTIFICATIONS_OP, app.uid, app.packageName)] =
            PermissionFlagConstants.MODE_ALLOWED

        assertEquals(PermissionFlagConstants.MODE_IGNORED, reader.read(RUN_IN_BACKGROUND_OP, app))
        assertEquals(PermissionFlagConstants.MODE_ERRORED, reader.read(RUN_ANY_IN_BACKGROUND_OP, app))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(ALL_FILES_OP, app))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(SENSITIVE_NOTIFICATIONS_OP, app))

        // Only the two blocked ops needed the platform.
        assertEquals(
            listOf(
                "checkOperationRaw(63, 10602, com.example.layered)",
                "checkOperationRaw(70, 10602, com.example.layered)",
            ),
            fake.calls.filter { it.startsWith("checkOperationRaw(") },
        )
    }

    @Test
    fun asksThePlatformForAnOpOutsideTheBatchListWithoutABatchRead() {
        val reader = reader(canaryPackagesPerUser = 0)
        val app = app("com.example.other", 10_603)
        fake.pkgOpModes[Triple(QUERY_ALL_PACKAGES_OP, app.uid, app.packageName)] = PermissionFlagConstants.MODE_ALLOWED

        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(QUERY_ALL_PACKAGES_OP, app))
        assertEquals(listOf("checkOperationRaw(91, 10603, com.example.other)"), fake.calls)
    }

    @Test
    fun sharesTheUidLevelReadBetweenThePackagesOfOneUid() {
        val reader = reader(canaryPackagesPerUser = 0)
        val first = app("com.example.shared.one", 10_604)
        val second = app("com.example.shared.two", 10_604)

        reader.read(RUN_IN_BACKGROUND_OP, first)
        reader.read(RUN_IN_BACKGROUND_OP, second)
        reader.read(RUN_ANY_IN_BACKGROUND_OP, first)

        assertEquals(1, fake.calls.count { it.startsWith("getUidOpModes(10604") })
        assertEquals(2, fake.calls.count { it.startsWith("getPackageOpModes(10604") })
        assertTrue(fake.calls.none { it.startsWith("checkOperationRaw(") })
    }

    @Test
    fun checksEveryAnswerForTheFirstPackagesOfEachUserAgainstThePlatform() {
        val reader = reader(canaryPackagesPerUser = 2)
        val packages = listOf(0, 10).flatMap { userId ->
            (0 until 3).map { index -> app("com.example.app$index", userId * 100_000 + 10_610 + index, userId) }
        }

        for (stagePass in 0 until 2) {
            for (app in packages) {
                reader.read(RUN_IN_BACKGROUND_OP, app)
                reader.read(RUN_ANY_IN_BACKGROUND_OP, app)
            }
        }

        // Two ops, two passes, for the first two packages of each of the two users.
        val checked = fake.calls.filter { it.startsWith("checkOperationRaw(") }
        assertEquals(2 * 2 * 2 * 2, checked.size)
        assertTrue(checked.none { it.endsWith("com.example.app2)") })
        assertEquals(packages.size, fake.calls.count { it.startsWith("getPackageOpModes(") })
        assertNull(reader.mismatchWarning)
    }

    @Test
    fun switchesOffOnTheFirstDisagreementAndNamesTheOpAndThePackage() {
        val reader = reader(canaryPackagesPerUser = 1)
        val suspended = app("com.example.suspended", 10_620)
        val later = app("com.example.later", 10_621)
        // The stored modes say allowed, but a suspension forces every answer of the platform to ignored.
        fake.restrictedUids.add(suspended.uid)

        assertEquals(PermissionFlagConstants.MODE_IGNORED, reader.read(RUN_IN_BACKGROUND_OP, suspended))
        assertEquals(
            "AppOps batch reads were switched off for this run: for RUN_IN_BACKGROUND of com.example.suspended " +
                "(uid 10620) they gave mode 0 where checkOperationRaw gave 1.",
            reader.mismatchWarning,
        )

        fake.calls.clear()
        fake.restrictedUids.add(later.uid)
        assertEquals(PermissionFlagConstants.MODE_IGNORED, reader.read(RUN_ANY_IN_BACKGROUND_OP, suspended))
        assertEquals(PermissionFlagConstants.MODE_IGNORED, reader.read(RUN_IN_BACKGROUND_OP, later))
        assertEquals(
            listOf(
                "checkOperationRaw(70, 10620, com.example.suspended)",
                "checkOperationRaw(63, 10621, com.example.later)",
            ),
            fake.calls,
        )
        assertTrue(reader.mismatchWarning.orEmpty().contains("com.example.suspended"))
    }

    @Test
    fun turnsItselfOffWithoutAWarningWhenThePlatformOffersNoBatchRead() {
        fake.batchModeReadsSupported = false
        val reader = reader(canaryPackagesPerUser = 1)
        val packages = (0 until 3).map { index -> app("com.example.app$index", 10_630 + index) }

        val modes = packages.map { reader.read(RUN_IN_BACKGROUND_OP, it) }

        assertEquals(List(3) { PermissionFlagConstants.MODE_ALLOWED }, modes)
        assertEquals(1, fake.calls.count { it.startsWith("getUidOpModes(") })
        assertEquals(0, fake.calls.count { it.startsWith("getPackageOpModes(") })
        assertEquals(3, fake.calls.count { it.startsWith("checkOperationRaw(") })
        assertNull(reader.mismatchWarning)
    }

    @Test
    fun asksThePlatformAboutAUidForTheRestOfTheRunOnceOneOfItsModesWasWritten() {
        val reader = reader(canaryPackagesPerUser = 0)
        val written = app("com.example.written", 10_640)
        val sharing = app("com.example.written.too", 10_640)
        val untouched = app("com.example.untouched", 10_641)
        for (app in listOf(written, sharing, untouched)) {
            assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_IN_BACKGROUND_OP, app))
        }

        // The mode changes behind the snapshot, as it does when a stage writes one.
        fake.pkgOpModes[Triple(RUN_IN_BACKGROUND_OP, written.uid, written.packageName)] =
            PermissionFlagConstants.MODE_IGNORED
        reader.onModeWritten(written.uid)
        fake.calls.clear()

        assertEquals(PermissionFlagConstants.MODE_IGNORED, reader.read(RUN_IN_BACKGROUND_OP, written))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_ANY_IN_BACKGROUND_OP, written))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_IN_BACKGROUND_OP, sharing))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_IN_BACKGROUND_OP, untouched))

        // Both packages of the written uid are asked op by op; the other uid keeps its snapshot.
        assertEquals(
            listOf(
                "checkOperationRaw(63, 10640, com.example.written)",
                "checkOperationRaw(70, 10640, com.example.written)",
                "checkOperationRaw(63, 10640, com.example.written.too)",
            ),
            fake.calls,
        )
    }

    @Test
    fun treatsABatchReadThatThrowsLikeOneThatIsUnavailable() {
        fake.failCalls("getPackageOpModes(")
        val reader = reader(canaryPackagesPerUser = 0)
        val app = app("com.example.app", 10_645)

        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_IN_BACKGROUND_OP, app))
        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_ANY_IN_BACKGROUND_OP, app))

        assertEquals(1, fake.calls.count { it.startsWith("getPackageOpModes(") })
        assertEquals(2, fake.calls.count { it.startsWith("checkOperationRaw(") })
        assertNull(reader.mismatchWarning)
    }

    @Test
    fun asksThePlatformForEverythingWhenNoOpsWereGivenToSnapshot() {
        val reader = AppOpModeReader(fake)
        val app = app("com.example.plain", 10_650)

        assertEquals(PermissionFlagConstants.MODE_ALLOWED, reader.read(RUN_IN_BACKGROUND_OP, app))
        assertEquals(listOf("checkOperationRaw(63, 10650, com.example.plain)"), fake.calls)
    }

    private fun reader(canaryPackagesPerUser: Int) = AppOpModeReader(
        appOpsGateway = fake,
        catalog = fake.appOpsCatalog,
        snapshotSwitchOps = setOf(
            RUN_IN_BACKGROUND_OP,
            RUN_ANY_IN_BACKGROUND_OP,
            ALL_FILES_OP,
            SENSITIVE_NOTIFICATIONS_OP,
        ),
        canaryPackagesPerUser = canaryPackagesPerUser,
    )

    private fun app(packageName: String, uid: Int, userId: Int = 0) = InstalledAppDescriptor(
        packageName = packageName,
        userId = userId,
        uid = uid,
        isSystemApp = false,
        targetSdkVersion = 36,
    )

    private companion object {
        const val RUN_IN_BACKGROUND_OP = 63
        const val RUN_ANY_IN_BACKGROUND_OP = 70
        const val QUERY_ALL_PACKAGES_OP = 91
        const val ALL_FILES_OP = 92
        const val SENSITIVE_NOTIFICATIONS_OP = 148
    }
}
