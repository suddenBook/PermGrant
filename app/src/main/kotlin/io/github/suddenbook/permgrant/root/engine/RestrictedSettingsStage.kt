package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.EnhancedConfirmationGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import java.util.TreeMap

/**
 * Stage 7: Clears Android 15+ Enhanced Confirmation Mode restrictions and grants backing AppOp
 * ACCESS_RESTRICTED_SETTINGS across API 33-37+.
 */
class RestrictedSettingsStage(
    private val packageGateway: PackageGateway,
    private val appOpsGateway: AppOpsGateway,
    private val enhancedConfirmationGateway: EnhancedConfirmationGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.RESTRICTED_SETTINGS

    /**
     * Audits or clears Restricted Settings and Enhanced Confirmation Mode locks across targeted users.
     *
     * @param context Shared execution context with scoped packages and AppOps lookup (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user restricted-settings metrics (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val ecmSupported = enhancedConfirmationGateway.isSupported()
        val restrictedOp = context.findOpCodeByName("ACCESS_RESTRICTED_SETTINGS")
        val userResults = ArrayList<StageUserMetrics>(context.userIds.size)

        for (userId in context.userIds) {
            if (context.isCancelled()) break
            val packages = context.packagesByUser[userId].orEmpty()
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
                if (!UidClassifier.isAppUid(app.uid)) {
                    expectedSkipped++
                    onProgress(userId, index + 1, packages.size)
                    return@forEachIndexed
                }

                // 1. Android 15+ Enhanced Confirmation Mode (ecm_enhanced_confirmation)
                var wasEcmRestricted = false
                var clearErrorDetail: String? = null
                if (ecmSupported) {
                    wasEcmRestricted = runCatching {
                        enhancedConfirmationGateway.isRestricted(
                            packageName = app.packageName,
                            settingIdentifier = PermissionFlagConstants.ECM_PROBE_SETTING_ACCESSIBILITY,
                            userId = userId,
                        )
                    }.getOrDefault(false)

                    if (wasEcmRestricted) {
                        if (dryRun) {
                            actionable++
                            breakdown["ECM_RESTRICTION"] = (breakdown["ECM_RESTRICTION"] ?: 0) + 1
                        } else {
                            runCatching {
                                enhancedConfirmationGateway.clearRestriction(app.packageName, userId)
                            }.onFailure { err ->
                                clearErrorDetail = "${err.javaClass.simpleName}: ${err.message}"
                            }
                        }
                    }
                }

                // 2. Backing AppOp ACCESS_RESTRICTED_SETTINGS (op 119 on API 33-37)
                if (restrictedOp != null) {
                    val outcome = AppOpModeEnforcer.ensureAllowed(
                        appOpsGateway = appOpsGateway,
                        opCode = restrictedOp,
                        uid = app.uid,
                        packageName = app.packageName,
                        dedicatedUid = context.isDedicatedUid(app.uid, packageGateway),
                        dryRun = dryRun,
                    )
                    when (outcome.status) {
                        AppOpModeEnforcer.Status.ALREADY_ALLOWED -> if (!wasEcmRestricted) alreadyClean++
                        AppOpModeEnforcer.Status.WOULD_GRANT -> {
                            actionable++
                            breakdown["ACCESS_RESTRICTED_SETTINGS"] =
                                (breakdown["ACCESS_RESTRICTED_SETTINGS"] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.GRANTED -> {
                            actionable++
                            if (outcome.uidConflictFixed) uidConflictsFixed++
                            breakdown["ACCESS_RESTRICTED_SETTINGS"] =
                                (breakdown["ACCESS_RESTRICTED_SETTINGS"] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.FAILED -> {
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} | ACCESS_RESTRICTED_SETTINGS -> ${outcome.errorMessage}")
                            }
                        }
                    }
                } else if (!wasEcmRestricted) {
                    alreadyClean++
                }

                // 3. Re-verify ECM after both clearRestriction and AppOp update
                if (wasEcmRestricted && !dryRun) {
                    val stillRestricted = runCatching {
                        enhancedConfirmationGateway.isRestricted(
                            packageName = app.packageName,
                            settingIdentifier = PermissionFlagConstants.ECM_PROBE_SETTING_ACCESSIBILITY,
                            userId = userId,
                        )
                    }.getOrDefault(true)
                    if (stillRestricted) {
                        failed++
                        if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                            val suffix = clearErrorDetail?.let { " ($it)" }.orEmpty()
                            errors.add("${app.packageName} remained ECM restricted$suffix")
                        }
                    } else {
                        actionable++
                        breakdown["ECM_RESTRICTION"] = (breakdown["ECM_RESTRICTION"] ?: 0) + 1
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
