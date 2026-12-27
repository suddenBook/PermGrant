package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies the list that says in which order the stages run, and that no stage gets lost on the way to a device. */
class StageRunOrderTest {
    @Test
    fun everyStageHasOnePlace() {
        assertEquals(StageId.entries, StageRunOrder.ALL.sorted())
    }

    @Test
    fun aDeviceWithoutHyperOsKeepsItsOrder() {
        assertEquals(
            listOf(
                StageId.RUNTIME_PERMISSIONS,
                StageId.APP_OPS,
                StageId.NOTIFICATIONS,
                StageId.NOTIFICATION_ACCESS,
                StageId.BACKGROUND_DATA,
                StageId.AUTO_REVOKE_HIBERNATION,
                StageId.RESTRICTED_SETTINGS,
                StageId.BATTERY_WHITELIST,
            ),
            StageRunOrder.ALL.filterNot { it.isHyperOsOnly },
        )
    }

    @Test
    fun aStageComesAfterThoseItBuildsOn() {
        val grantsHyperOsTakesBack = listOf(
            StageId.RUNTIME_PERMISSIONS,
            StageId.APP_OPS,
            StageId.HYPEROS_PERMISSIONS,
            StageId.HYPEROS_AUTOSTART,
            StageId.NOTIFICATIONS,
        )
        val neededBefore = mapOf(
            StageId.HYPEROS_PERMISSIONS to listOf(StageId.RUNTIME_PERMISSIONS, StageId.APP_OPS),
            StageId.HYPEROS_GRANT_RECORD to grantsHyperOsTakesBack,
            StageId.NOTIFICATION_ACCESS to listOf(StageId.HYPEROS_AUTOSTART),
            StageId.BATTERY_WHITELIST to listOf(StageId.HYPEROS_BATTERY),
        )

        for ((stage, needed) in neededBefore) {
            val before = StageRunOrder.ALL.takeWhile { it != stage }
            assertTrue("$stage runs after $before", before.containsAll(needed))
        }
    }

    @Test
    fun arrangesTheStagesOfADeviceAndRefusesAnIncompleteSet() {
        for (isHyperOs in listOf(false, true)) {
            val available = StageId.availableOn(isHyperOs).map(::stage)

            assertEquals(
                StageRunOrder.ALL.filter { it in StageId.availableOn(isHyperOs) },
                StageRunOrder.arrange(available.reversed(), isHyperOs).map { it.stageId },
            )
            val oneTooFew = available.drop(1)
            val oneTwice = available + stage(StageId.APP_OPS)
            for (unfit in listOf(oneTooFew, oneTwice)) {
                assertThrows(IllegalStateException::class.java) { StageRunOrder.arrange(unfit, isHyperOs) }
            }
        }
        val everything = StageId.entries.map(::stage)
        assertThrows(IllegalStateException::class.java) { StageRunOrder.arrange(everything, isHyperOs = false) }
    }

    private fun stage(id: StageId) = object : PermissionStage {
        override val stageId = id
        override fun execute(
            context: StageExecutionContext,
            onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
        ): StageExecutionResult = error("is only arranged")
    }
}
