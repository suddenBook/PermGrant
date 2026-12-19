package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * One progress report of a running stage. The package counts cover every user of the stage together, so they only
 * ever grow while the stage runs; [currentUserId] names the user being worked on.
 */
@Serializable
data class StageProgressUpdate(
    val stageIndex: Int,
    val totalStages: Int,
    val stageId: StageId,
    val currentUserId: Int,
    val processedPackages: Int,
    val totalPackages: Int,
)
