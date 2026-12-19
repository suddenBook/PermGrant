package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.HibernationGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway
import java.util.TreeMap

/**
 * Stage 6: Exempts packages from "Manage app if unused" (auto-revoke), applies inverted AppOp
 * AUTO_REVOKE_PERMISSIONS_IF_UNUSED = MODE_IGNORED fallback, un-hibernates packages, and grants
 * SYSTEM_EXEMPT_FROM_HIBERNATION where supported.
 */
class AutoRevokeHibernationStage(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val appOpsGateway: AppOpsGateway,
    private val hibernationGateway: HibernationGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.AUTO_REVOKE_HIBERNATION

    /**
     * Audits or disables unused-app permission revocation and hibernation across targeted users.
     *
     * @param context Shared execution context with scoped packages and AppOps lookup (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user auto-revoke and hibernation metrics (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val autoRevokeOp = context.findOpCodeByName("AUTO_REVOKE_PERMISSIONS_IF_UNUSED")
        val exemptHibernationOp = context.findOpCodeByName("SYSTEM_EXEMPT_FROM_HIBERNATION")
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
                    // Core OS UIDs (< 10000) are inherently exempt from auto-revoke and hibernation by AOSP design.
                    expectedSkipped++
                    onProgress(userId, index + 1, packages.size)
                    return@forEachIndexed
                }

                // 1. Auto-revoke exemption (Note: op AUTO_REVOKE_PERMISSIONS_IF_UNUSED is INVERTED -> MODE_IGNORED = exempt)
                val currentlyExempt = runCatching {
                    permissionGateway.isAutoRevokeExempted(app.packageName, userId)
                }.getOrDefault(false)

                if (currentlyExempt) {
                    alreadyClean++
                } else if (dryRun) {
                    actionable++
                    breakdown["AUTO_REVOKE_EXEMPT"] = (breakdown["AUTO_REVOKE_EXEMPT"] ?: 0) + 1
                } else {
                    runCatching { permissionGateway.setAutoRevokeExempted(app.packageName, true, userId) }
                    var verified = runCatching {
                        permissionGateway.isAutoRevokeExempted(app.packageName, userId)
                    }.getOrDefault(false)

                    if (!verified && autoRevokeOp != null) {
                        runCatching {
                            appOpsGateway.setMode(autoRevokeOp, app.uid, app.packageName, PermissionFlagConstants.MODE_IGNORED)
                        }
                        verified = runCatching {
                            permissionGateway.isAutoRevokeExempted(app.packageName, userId)
                        }.getOrDefault(false)
                    }

                    if (verified) {
                        actionable++
                        breakdown["AUTO_REVOKE_EXEMPT"] = (breakdown["AUTO_REVOKE_EXEMPT"] ?: 0) + 1
                    } else {
                        failed++
                        if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                            errors.add("${app.packageName} (uid=${app.uid}) remained not auto-revoke exempted")
                        }
                    }
                }

                // 2. Un-hibernate per-user (and globally on primary user 0)
                val hibernatingUser = runCatching {
                    hibernationGateway.isHibernatingForUser(app.packageName, userId)
                }.getOrDefault(false)
                if (hibernatingUser) {
                    if (dryRun) {
                        actionable++
                        breakdown["UNHIBERNATE_USER"] = (breakdown["UNHIBERNATE_USER"] ?: 0) + 1
                    } else {
                        runCatching {
                            hibernationGateway.setHibernatingForUser(app.packageName, userId, false)
                            actionable++
                            breakdown["UNHIBERNATE_USER"] = (breakdown["UNHIBERNATE_USER"] ?: 0) + 1
                        }.onFailure { err ->
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} (unhibernate user) -> ${err.javaClass.simpleName}: ${err.message}")
                            }
                        }
                    }
                }
                if (userId == 0) {
                    val hibernatingGlobal = runCatching {
                        hibernationGateway.isHibernatingGlobally(app.packageName)
                    }.getOrDefault(false)
                    if (hibernatingGlobal) {
                        if (dryRun) {
                            actionable++
                            breakdown["UNHIBERNATE_GLOBAL"] = (breakdown["UNHIBERNATE_GLOBAL"] ?: 0) + 1
                        } else {
                            runCatching {
                                hibernationGateway.setHibernatingGlobally(app.packageName, false)
                                actionable++
                                breakdown["UNHIBERNATE_GLOBAL"] = (breakdown["UNHIBERNATE_GLOBAL"] ?: 0) + 1
                            }.onFailure { err ->
                                failed++
                                if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                    errors.add("${app.packageName} (unhibernate global) -> ${err.javaClass.simpleName}: ${err.message}")
                                }
                            }
                        }
                    }
                }

                // 3. SYSTEM_EXEMPT_FROM_HIBERNATION AppOp (API 34+)
                if (exemptHibernationOp != null) {
                    val outcome = AppOpModeEnforcer.ensureAllowed(
                        appOpsGateway = appOpsGateway,
                        opCode = exemptHibernationOp,
                        uid = app.uid,
                        packageName = app.packageName,
                        dedicatedUid = context.isDedicatedUid(app.uid, packageGateway),
                        dryRun = dryRun,
                    )
                    when (outcome.status) {
                        AppOpModeEnforcer.Status.ALREADY_ALLOWED -> alreadyClean++
                        AppOpModeEnforcer.Status.WOULD_GRANT -> {
                            actionable++
                            breakdown["SYSTEM_EXEMPT_FROM_HIBERNATION"] =
                                (breakdown["SYSTEM_EXEMPT_FROM_HIBERNATION"] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.GRANTED -> {
                            actionable++
                            if (outcome.uidConflictFixed) uidConflictsFixed++
                            breakdown["SYSTEM_EXEMPT_FROM_HIBERNATION"] =
                                (breakdown["SYSTEM_EXEMPT_FROM_HIBERNATION"] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.FAILED -> {
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} | SYSTEM_EXEMPT_FROM_HIBERNATION -> ${outcome.errorMessage}")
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
