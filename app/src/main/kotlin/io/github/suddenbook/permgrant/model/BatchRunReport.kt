package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Encapsulates the full output of a batch audit (dry run) or permission-granting execution. */
@Serializable
data class BatchRunReport(
    val timestampEpochMs: Long,
    val dryRun: Boolean,
    val cancelled: Boolean,
    val totalElapsedMs: Long,
    val userIds: List<Int>,
    val stageResults: List<StageExecutionResult>,
    val appOpsFlushed: Boolean,
    val warnings: List<String> = emptyList(),
    /** True when the run ended early because SystemServer died; the stages after that point never ran. */
    val aborted: Boolean = false,
    /** Names the build the run took place on, which only matters on HyperOS and MIUI; null everywhere else. */
    val hyperOsBuild: String? = null,
)
