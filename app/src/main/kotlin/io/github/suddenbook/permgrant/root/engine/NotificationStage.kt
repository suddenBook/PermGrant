package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * Stage 3: Enables package notifications and OP_POST_NOTIFICATION for apps declaring
 * POST_NOTIFICATIONS or targeting SDK < 33, reporting SDK 33+ non-declaring apps as expected skips.
 */
class NotificationStage(
    private val packageGateway: PackageGateway,
    private val notificationGateway: NotificationGateway,
    private val appOpsGateway: AppOpsGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.NOTIFICATIONS

    /**
     * Audits or enables app notification posting across every targeted user profile.
     *
     * @param context Shared execution context with scoped packages and AppOps lookup (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user notification metrics (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val postNotifOp = context.findOpCodeByName("POST_NOTIFICATION")
        val userResults = ArrayList<StageUserMetrics>(context.userIds.size)

        for (userId in context.userIds) {
            if (context.isCancelled()) break
            val packages = context.packagesByUser[userId].orEmpty()
            var actionable = 0
            var alreadyClean = 0
            var expectedSkipped = 0
            var failed = 0
            val errors = ArrayList<String>()

            if (packages.isEmpty()) {
                onProgress(userId, 1, 1)
            }

            packages.forEachIndexed { index, app ->
                if (context.isCancelled()) return@forEachIndexed
                val declaresPostNotif = PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS in app.requestedPermissions
                val eligible = declaresPostNotif || app.targetSdkVersion < 33

                val currentlyEnabled = runCatching {
                    notificationGateway.areNotificationsEnabledForPackage(app.packageName, app.uid)
                }.getOrElse { err ->
                    failed++
                    if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                        errors.add("${app.packageName} -> ${err.javaClass.simpleName}: ${err.message}")
                    }
                    onProgress(userId, index + 1, packages.size)
                    return@forEachIndexed
                }

                if (!eligible) {
                    if (currentlyEnabled) alreadyClean++ else expectedSkipped++
                    onProgress(userId, index + 1, packages.size)
                    return@forEachIndexed
                }

                var packageMutated = false
                if (!currentlyEnabled) {
                    if (dryRun) {
                        actionable++
                        packageMutated = true
                    } else {
                        runCatching {
                            notificationGateway.setNotificationsEnabledForPackage(app.packageName, app.uid, true)
                            val verified = notificationGateway.areNotificationsEnabledForPackage(app.packageName, app.uid)
                            if (verified) {
                                actionable++
                                packageMutated = true
                            } else {
                                failed++
                                if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                    errors.add("${app.packageName} remained disabled (targetSdk=${app.targetSdkVersion})")
                                }
                            }
                        }.onFailure { err ->
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} -> ${err.javaClass.simpleName}: ${err.message}")
                            }
                        }
                    }
                }

                if (postNotifOp != null) {
                    val opOutcome = AppOpModeEnforcer.ensureAllowed(
                        appOpsGateway = appOpsGateway,
                        opCode = postNotifOp,
                        uid = app.uid,
                        packageName = app.packageName,
                        dedicatedUid = context.isDedicatedUid(app.uid, packageGateway),
                        dryRun = dryRun,
                    )
                    if (!packageMutated) {
                        when (opOutcome.status) {
                            AppOpModeEnforcer.Status.WOULD_GRANT,
                            AppOpModeEnforcer.Status.GRANTED,
                            -> {
                                actionable++
                                packageMutated = true
                            }
                            AppOpModeEnforcer.Status.ALREADY_ALLOWED -> if (currentlyEnabled) alreadyClean++
                            AppOpModeEnforcer.Status.FAILED -> {
                                failed++
                                if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                    errors.add("${app.packageName} | POST_NOTIFICATION -> ${opOutcome.errorMessage}")
                                }
                            }
                        }
                    }
                } else if (!packageMutated && currentlyEnabled) {
                    alreadyClean++
                }

                onProgress(userId, index + 1, packages.size)
            }

            userResults.add(
                StageUserMetrics(
                    userId = userId,
                    packagesEvaluated = packages.size,
                    actionableCount = actionable,
                    alreadyCleanCount = alreadyClean,
                    expectedSkippedCount = expectedSkipped,
                    failedCount = failed,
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
