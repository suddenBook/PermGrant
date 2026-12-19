package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.fakes.FakeDeviceGateways
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies what the stages share through the run context: the loop over users and packages, the cancellation
 * signal, and the knowledge of which ops follow a runtime permission.
 */
class StageExecutionContextTest {
    @Test
    fun visitsEveryPackageOfEveryUserAndReportsProgressAfterEachOne() {
        val fake = deviceWithPackagesPerUser(0 to 2, 10 to 0, 11 to 3)
        val context = fake.stageContext(RunConfiguration(dryRun = true))
        val progress = ArrayList<String>()
        val visited = ArrayList<String>()

        val result = context.runStage(StageId.APP_OPS, { userId, processed, total ->
            progress.add("$userId:$processed/$total")
        }) { pass ->
            pass.forEachPackage { app -> visited.add("${pass.userId}:${app.packageName}") }
        }

        assertEquals(StageId.APP_OPS, result.stageId)
        assertTrue(result.dryRun)
        assertEquals(listOf(0, 10, 11), result.perUserMetrics.map { it.userId })
        assertEquals(listOf(2, 0, 3), result.perUserMetrics.map { it.packagesEvaluated })
        assertEquals(listOf("0:app0", "0:app1", "11:app0", "11:app1", "11:app2"), visited)
        // A user without packages still reports itself as done.
        assertEquals(listOf("0:1/2", "0:2/2", "10:1/1", "11:1/3", "11:2/3", "11:3/3"), progress)
    }

    @Test
    fun stopsBeforeTheNextPackageAndTheNextUserOnceCancelled() {
        val fake = deviceWithPackagesPerUser(0 to 3, 10 to 3)
        val visited = ArrayList<String>()
        val cancellation = RunCancellation { visited.size >= 2 }
        val context = fake.stageContext(RunConfiguration(dryRun = true), cancellation = cancellation)

        val result = context.runStage(StageId.APP_OPS, { _, _, _ -> }) { pass ->
            pass.forEachPackage { app -> visited.add("${pass.userId}:${app.packageName}") }
        }

        assertEquals(listOf("0:app0", "0:app1"), visited)
        assertEquals(listOf(0), result.perUserMetrics.map { it.userId })
        assertEquals(2, result.perUserMetrics.single().packagesEvaluated)
        assertTrue(cancellation.stoppedWork)
    }

    @Test
    fun remembersACancelRequestOnlyWhenALoopAskedAndKeepsTheAnswerForTheRestOfTheRun() {
        var requested = false
        val cancellation = RunCancellation { requested }

        assertFalse(cancellation.shouldStop())
        requested = true
        // Nobody has asked since the request arrived, so no work was given up yet.
        assertFalse(cancellation.stoppedWork)

        assertTrue(cancellation.shouldStop())
        assertTrue(cancellation.stoppedWork)
        requested = false
        assertTrue(cancellation.shouldStop())
    }

    @Test
    fun treatsAnOpAsFollowingAPermissionWhenTheOpItSwitchesOnDoes() {
        val fake = FakeDeviceGateways()
        val context = fake.stageContext(RunConfiguration(dryRun = true))

        assertEquals(setOf(0, 11, 26), context.permissionDerivedOpCodes)
        assertTrue(context.followsPermission(26))
        // WIFI_SCAN (10) has a normal permission of its own but switches on COARSE_LOCATION (0).
        assertTrue(context.followsPermission(10))
        // Special-access permissions are not runtime permissions, and unknown ops follow nothing.
        assertFalse(context.followsPermission(24))
        assertFalse(context.followsPermission(92))
        assertFalse(context.followsPermission(63))
        assertFalse(context.followsPermission(9999))
        assertEquals(63, context.findOpCodeByName("RUN_IN_BACKGROUND"))
    }

    private fun deviceWithPackagesPerUser(vararg packageCounts: Pair<Int, Int>): FakeDeviceGateways {
        val fake = FakeDeviceGateways()
        for ((userId, count) in packageCounts) {
            fake.packagesByUser[userId] = (0 until count).mapTo(ArrayList()) { index ->
                InstalledAppDescriptor(
                    packageName = "app$index",
                    userId = userId,
                    uid = userId * 100_000 + 10_000 + index,
                    isSystemApp = false,
                    targetSdkVersion = 36,
                )
            }
        }
        return fake
    }
}
