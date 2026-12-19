package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Streams real-time progress from the root engine back to the UI process over AIDL.
 *
 * @property stageIndex Zero-based index of the currently executing stage (shape: scalar Int, units: index).
 * @property totalStages Total number of enabled stages in the run (shape: scalar Int, units: count).
 * @property stageId Identifier of the active stage (shape: scalar StageId, units: enum identifier).
 * @property currentUserId Android user profile currently being processed (shape: scalar Int, units: Android user ID).
 * @property processedPackages Packages completed so far in the current user slice (shape: scalar Int, units: packages).
 * @property totalPackages Total packages in the current user slice (shape: scalar Int, units: packages).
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
