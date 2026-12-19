package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Streams real-time progress from the root engine back to the UI process over AIDL. */
@Serializable
data class StageProgressUpdate(
    val stageIndex: Int,
    val totalStages: Int,
    val stageId: StageId,
    val currentUserId: Int,
    val processedPackages: Int,
    val totalPackages: Int,
)
