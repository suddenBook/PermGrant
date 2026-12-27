package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.AppOpSafetyClassifier
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway

/**
 * Holds the preloaded device state of one run and what its stages share: the AppOps mode reader and enforcer, the
 * cancellation signal, and the loop over the targeted users.
 */
class StageExecutionContext(
    val config: RunConfiguration,
    val userIds: List<Int>,
    val packagesByUser: Map<Int, List<InstalledAppDescriptor>>,
    val appOpsCatalog: List<AppOpDescriptor>,
    appOpsGateway: AppOpsGateway,
    val permissionDerivedOpCodes: Set<Int> = emptySet(),
    private val partlyScopedUids: Set<Int> = emptySet(),
    private val cancellation: RunCancellation = RunCancellation(),
    val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val partlyScopedAppIds: Set<Int> = partlyScopedUids.mapTo(HashSet(), UidClassifier::extractAppId)

    /** AppOp lookup indexed by numeric opCode. */
    val appOpsByCode: Map<Int, AppOpDescriptor> = appOpsCatalog.associateBy { it.opCode }

    /** AppOp lookup indexed by canonical internal opName. */
    val appOpsByName: Map<String, AppOpDescriptor> =
        appOpsCatalog.filter { it.opName.isNotEmpty() }.associateBy { it.opName }

    /** Answers AppOps mode questions for the run, from one batch read per package where that is enough. */
    val opModes: AppOpModeReader = AppOpModeReader(appOpsGateway, appOpsCatalog, switchOpsAnyStageReads())

    /** Audits and enforces AppOps modes on behalf of every stage of the run. */
    val appOps: AppOpModeEnforcer = AppOpModeEnforcer(appOpsGateway, config.dryRun, ::followsPermission, opModes)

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

    /**
     * Lists the switch ops whose mode a stage may ask for in this run. Batch reads are limited to them, which keeps
     * the access history of every other op out of the replies.
     */
    private fun switchOpsAnyStageReads(): Set<Int> {
        val switchOps = HashSet<Int>()
        for (descriptor in appOpsCatalog) {
            if (descriptor.switchOp < 0 || followsPermission(descriptor.opCode)) continue
            val audited = AppOpSafetyClassifier.isAuditedByAnyStage(
                descriptor = descriptor,
                tier = AppOpSafetyClassifier.classify(descriptor, appOpsByCode),
                includeUndeclared = config.stages.includeUndeclaredAppOps,
                includeHazardous = config.stages.includeHazardousAppOps,
            )
            if (audited) switchOps.add(descriptor.switchOp)
        }
        return switchOps
    }

    /**
     * Tells whether a uid also hosts a package the run must not touch, because the user excluded it or its category
     * is out of scope. A change that applies to the whole uid would reach that package as well.
     */
    fun sharesUidWithOutOfScopePackage(uid: Int): Boolean = uid in partlyScopedUids

    /** Answers the same question for a change that applies to an app id, and with it to every user at once. */
    fun sharesAppIdWithOutOfScopePackage(uid: Int): Boolean = UidClassifier.extractAppId(uid) in partlyScopedAppIds

    /** Asked by every loop before its next unit of work; true once the run is cancelled. */
    fun shouldStop(): Boolean = cancellation.shouldStop()

    /**
     * Runs a stage's work for each targeted user until the run is cancelled and assembles the stage result. A user
     * whose pass was cut short, by a cancel, an abort or an unexpected error, still reports what it got to, so no
     * change that was already made goes missing from the report.
     *
     * @param visitsUsersAfterCancel for a stage that has something to do for every user even then. It has to find out
     * by itself that the run is cancelled.
     */
    fun runStage(
        stageId: StageId,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
        visitsUsersAfterCancel: Boolean = false,
        perUser: (StageUserPass) -> Unit,
    ): StageExecutionResult {
        val startMs = nowMs()
        val perUserMetrics = ArrayList<StageUserMetrics>(userIds.size)
        fun result() = StageExecutionResult(
            stageId = stageId,
            dryRun = config.dryRun,
            elapsedMs = (nowMs() - startMs).coerceAtLeast(0L),
            perUserMetrics = perUserMetrics,
        )

        for (userId in userIds) {
            if (shouldStop() && !visitsUsersAfterCancel) break
            val pass = StageUserPass(userId, packagesByUser[userId].orEmpty(), this, onProgress)
            try {
                perUser(pass)
            } catch (abort: RunAbortedException) {
                perUserMetrics.add(pass.metrics.build())
                abort.partialStage = result()
                throw abort
            } catch (error: Exception) {
                pass.metrics.fail("user $userId: the stage stopped unexpectedly", error)
            }
            perUserMetrics.add(pass.metrics.build())
        }
        return result()
    }
}
