package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.NetworkPolicyGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import java.util.TreeMap

/**
 * Stage 5: Grants unrestricted metered background data via INetworkPolicyManager for application
 * UIDs (appId >= 10000) and enforces RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND AppOps.
 */
class BackgroundDataStage(
    private val packageGateway: PackageGateway,
    private val networkPolicyGateway: NetworkPolicyGateway,
    private val appOpsGateway: AppOpsGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.BACKGROUND_DATA

    /**
     * Audits or grants unrestricted background data policies and background execution AppOps per user.
     *
     * @param context Shared execution context with scoped packages and AppOps lookup (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user background data metrics (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val runInBgOp = context.findOpCodeByName("RUN_IN_BACKGROUND")
        val runAnyInBgOp = context.findOpCodeByName("RUN_ANY_IN_BACKGROUND")
        val bgOps = listOfNotNull(
            runInBgOp?.let { "RUN_IN_BACKGROUND" to it },
            runAnyInBgOp?.let { "RUN_ANY_IN_BACKGROUND" to it },
        )

        val userResults = ArrayList<StageUserMetrics>(context.userIds.size)
        for (userId in context.userIds) {
            if (context.isCancelled()) break
            val packages = context.packagesByUser[userId].orEmpty()
            val processedNetPolicyUids = HashSet<Int>()
            var actionable = 0
            var alreadyClean = 0
            var uidConflictsFixed = 0
            var expectedSkipped = 0
            var failed = 0
            val breakdown = TreeMap<String, Int>()
            val errors = ArrayList<String>()

            if (packages.isEmpty()) {
                onProgress(userId, 1, 1)
            }

            packages.forEachIndexed { index, app ->
                if (context.isCancelled()) return@forEachIndexed

                // Core OS UIDs (< 10000) are inherently unrestricted in network policy and background execution.
                if (!UidClassifier.isAppUid(app.uid)) {
                    expectedSkipped++
                    onProgress(userId, index + 1, packages.size)
                    return@forEachIndexed
                }

                // 1. Metered background data allowlist via INetworkPolicyManager (application UIDs only)
                if (processedNetPolicyUids.add(app.uid)) {
                    runCatching {
                        val currentPolicy = networkPolicyGateway.getUidPolicy(app.uid)
                        val desiredPolicy =
                            (currentPolicy and PermissionFlagConstants.NETWORK_POLICY_REJECT_METERED_BACKGROUND.inv()) or
                                PermissionFlagConstants.NETWORK_POLICY_ALLOW_METERED_BACKGROUND
                        if (currentPolicy == desiredPolicy) {
                            alreadyClean++
                        } else if (dryRun) {
                            actionable++
                            breakdown["UNRESTRICTED_BACKGROUND_DATA"] =
                                (breakdown["UNRESTRICTED_BACKGROUND_DATA"] ?: 0) + 1
                        } else {
                            networkPolicyGateway.setUidPolicy(app.uid, desiredPolicy)
                            actionable++
                            breakdown["UNRESTRICTED_BACKGROUND_DATA"] =
                                (breakdown["UNRESTRICTED_BACKGROUND_DATA"] ?: 0) + 1
                        }
                    }.onFailure { err ->
                        failed++
                        if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                            errors.add("${app.packageName} (uid=${app.uid}, netpolicy) -> ${err.javaClass.simpleName}: ${err.message}")
                        }
                    }
                }

                // 2. Background execution AppOps (RUN_IN_BACKGROUND & RUN_ANY_IN_BACKGROUND)
                val dedicatedUid = context.isDedicatedUid(app.uid, packageGateway)
                for ((opName, opCode) in bgOps) {
                    val outcome = AppOpModeEnforcer.ensureAllowed(
                        appOpsGateway = appOpsGateway,
                        opCode = opCode,
                        uid = app.uid,
                        packageName = app.packageName,
                        dedicatedUid = dedicatedUid,
                        dryRun = dryRun,
                    )
                    when (outcome.status) {
                        AppOpModeEnforcer.Status.ALREADY_ALLOWED -> alreadyClean++
                        AppOpModeEnforcer.Status.WOULD_GRANT -> {
                            actionable++
                            breakdown[opName] = (breakdown[opName] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.GRANTED -> {
                            actionable++
                            if (outcome.uidConflictFixed) uidConflictsFixed++
                            breakdown[opName] = (breakdown[opName] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.FAILED -> {
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} | $opName -> ${outcome.errorMessage}")
                            }
                        }
                    }
                }

                onProgress(userId, index + 1, packages.size)
            }

            userResults.add(
                StageUserMetrics(
                    userId = userId,
                    packagesEvaluated = packages.size,
                    actionableCount = actionable,
                    alreadyCleanCount = alreadyClean,
                    uidConflictsFixedCount = uidConflictsFixed,
                    expectedSkippedCount = expectedSkipped,
                    failedCount = failed,
                    breakdownByKey = breakdown,
                    errorSamples = errors,
                ),
            )
        }

        return StageExecutionResult(
            stageId = stageId,
            dryRun = dryRun,
            elapsedMs = (context.nowMs() - startMs).coerceAtLeast(0L),
            perUserMetrics = userResults,
        )
    }
}
