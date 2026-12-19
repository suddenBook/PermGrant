package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway

/**
 * Holds the preloaded device state of one run and what its stages share: the AppOps enforcer, the cancellation
 * signal, and the loop over the targeted users.
 */
class StageExecutionContext(
    val config: RunConfiguration,
    val userIds: List<Int>,
    val packagesByUser: Map<Int, List<InstalledAppDescriptor>>,
    val appOpsCatalog: List<AppOpDescriptor>,
    appOpsGateway: AppOpsGateway,
    val permissionDerivedOpCodes: Set<Int> = emptySet(),
    private val cancellation: RunCancellation = RunCancellation(),
    val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    /** AppOp lookup indexed by numeric opCode. */
    val appOpsByCode: Map<Int, AppOpDescriptor> = appOpsCatalog.associateBy { it.opCode }

    /** AppOp lookup indexed by canonical internal opName. */
    val appOpsByName: Map<String, AppOpDescriptor> =
        appOpsCatalog.filter { it.opName.isNotEmpty() }.associateBy { it.opName }

    /** Audits and enforces AppOps modes on behalf of every stage of the run. */
    val appOps: AppOpModeEnforcer = AppOpModeEnforcer(appOpsGateway, config.dryRun, ::followsPermission)

    /** Resolves an AppOp's numeric opCode by canonical internal name without hardcoding indices. */
    fun findOpCodeByName(opName: String): Int? = appOpsByName[opName]?.opCode

    /**
     * Tells whether an op's mode is derived from a runtime permission. Modes are kept per switch op, so an op
     * follows a permission as soon as the op it switches on does.
     */
    fun followsPermission(opCode: Int): Boolean {
        val switchOp = appOpsByCode[opCode]?.switchOp?.takeIf { it >= 0 } ?: opCode
        return switchOp in permissionDerivedOpCodes
    }

    /** Asked by every loop before its next unit of work; true once the run is cancelled. */
    fun shouldStop(): Boolean = cancellation.shouldStop()

    /**
     * Runs a stage's work for each targeted user until the run is cancelled and assembles the stage result. A user
     * whose pass was cut short still reports what it got to.
     */
    fun runStage(
        stageId: StageId,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
        perUser: (StageUserPass) -> Unit,
    ): StageExecutionResult {
        val startMs = nowMs()
        val perUserMetrics = ArrayList<StageUserMetrics>(userIds.size)
        for (userId in userIds) {
            if (shouldStop()) break
            val pass = StageUserPass(userId, packagesByUser[userId].orEmpty(), this, onProgress)
            perUser(pass)
            perUserMetrics.add(pass.metrics.build())
        }
        return StageExecutionResult(
            stageId = stageId,
            dryRun = config.dryRun,
            elapsedMs = (nowMs() - startMs).coerceAtLeast(0L),
            perUserMetrics = perUserMetrics,
        )
    }
}
