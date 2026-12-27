package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.StageId

/** States once in which order the stages of a run follow each other. The UI shows them in an order of its own. */
internal object StageRunOrder {
    /** Every stage there is, the one that runs first in front. */
    val ALL: List<StageId> = listOf(
        StageId.RUNTIME_PERMISSIONS,
        StageId.APP_OPS,
        // Lifts what still limits the grants of the two stages before it.
        StageId.HYPEROS_PERMISSIONS,
        // A notification listener is connected only while its app may autostart, so this comes before the grant.
        StageId.HYPEROS_AUTOSTART,
        StageId.NOTIFICATIONS,
        // Everything before this grants what HyperOS takes back unless it is on record.
        StageId.HYPEROS_GRANT_RECORD,
        StageId.HYPEROS_NOTIFICATION_DISPLAY,
        StageId.NOTIFICATION_ACCESS,
        StageId.BACKGROUND_DATA,
        StageId.AUTO_REVOKE_HIBERNATION,
        StageId.RESTRICTED_SETTINGS,
        StageId.HYPEROS_NETWORK,
        // The battery saver keeps only the apps this stage exempts on the allowlist the last one fills.
        StageId.HYPEROS_BATTERY,
        StageId.BATTERY_WHITELIST,
    )

    /**
     * Arranges the stages built for a device. They have to be exactly the ones the device can run, because a stage the
     * UI offers and nobody runs would go unnoticed.
     */
    fun arrange(stages: List<PermissionStage>, isHyperOs: Boolean): List<PermissionStage> {
        val arranged = stages.sortedBy { stage -> ALL.indexOf(stage.stageId) }
        val built = arranged.map { it.stageId }
        val expected = ALL.filter { stageId -> isHyperOs || !stageId.isHyperOsOnly }
        check(built == expected) { "The stages of this device are $expected, but $built were built" }
        return arranged
    }
}
