package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    }

    private fun stage(id: StageId) = object : PermissionStage {
        override val stageId = id
        override fun execute(
            context: StageExecutionContext,
            onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
        ): StageExecutionResult = error("is only arranged")
    }
}
