package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.NotificationGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import java.util.TreeMap

/**
 * Stage 4: Audits or grants NotificationListenerService access for installed listener components,
 * Do Not Disturb (Notification Policy) access for declaring packages, and sensitive-notification access.
 */
class NotificationAccessStage(
    private val packageGateway: PackageGateway,
    private val notificationGateway: NotificationGateway,
    private val appOpsGateway: AppOpsGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.NOTIFICATION_ACCESS

    /**
     * Audits or grants NotificationListenerService components and DND policy access per user.
     *
     * @param context Shared execution context with scoped packages and AppOps lookup (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per scoped package/component (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user notification-access metrics (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val receiveSensitiveOp = context.findOpCodeByName("RECEIVE_SENSITIVE_NOTIFICATIONS")
        val userResults = ArrayList<StageUserMetrics>(context.userIds.size)

        for (userId in context.userIds) {
            if (context.isCancelled()) break
            val packages = context.packagesByUser[userId].orEmpty()
            val scopedByName = packages.associateBy { it.packageName }

            var actionable = 0
            var alreadyClean = 0
            var uidConflictsFixed = 0
            var failed = 0
            val breakdown = TreeMap<String, Int>()
            val errors = ArrayList<String>()
            val processedSensitivePackages = HashSet<String>()

            val installedListeners = runCatching {
                packageGateway.queryNotificationListenerServices(userId)
            }.getOrDefault(emptyList()).filter { component -> component.packageName in scopedByName }

            val enabledListeners = runCatching {
                notificationGateway.getEnabledNotificationListeners(userId)
            }.getOrDefault(emptySet())

            val dndCandidates = packages.filter { app ->
                PermissionFlagConstants.PERMISSION_ACCESS_NOTIFICATION_POLICY in app.requestedPermissions
            }

            val totalWork = (installedListeners.size + dndCandidates.size).coerceAtLeast(1)
            var completedWork = 0

            for (component in installedListeners) {
                if (context.isCancelled()) break
                val isEnabled = component in enabledListeners
                if (isEnabled) {
                    alreadyClean++
                } else if (dryRun) {
                    actionable++
                    breakdown["NOTIFICATION_LISTENER"] = (breakdown["NOTIFICATION_LISTENER"] ?: 0) + 1
                } else {
                    runCatching {
                        notificationGateway.setNotificationListenerAccessGranted(component, userId, true)
                    }.onSuccess {
                        actionable++
                        breakdown["NOTIFICATION_LISTENER"] = (breakdown["NOTIFICATION_LISTENER"] ?: 0) + 1
                    }.onFailure { err ->
                        failed++
                        if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                            errors.add("${component.flatten()} -> ${err.javaClass.simpleName}: ${err.message}")
                        }
                    }
                }

                if (receiveSensitiveOp != null && processedSensitivePackages.add(component.packageName)) {
                    val ownerApp = scopedByName[component.packageName]
                    if (ownerApp != null) {
                        val sensitiveOutcome = AppOpModeEnforcer.ensureAllowed(
                            appOpsGateway = appOpsGateway,
                            opCode = receiveSensitiveOp,
                            uid = ownerApp.uid,
                            packageName = ownerApp.packageName,
                            dedicatedUid = context.isDedicatedUid(ownerApp.uid, packageGateway),
                            dryRun = dryRun,
                        )
                        when (sensitiveOutcome.status) {
                            AppOpModeEnforcer.Status.ALREADY_ALLOWED -> alreadyClean++
                            AppOpModeEnforcer.Status.WOULD_GRANT -> {
                                actionable++
                                breakdown["RECEIVE_SENSITIVE_NOTIFICATIONS"] =
                                    (breakdown["RECEIVE_SENSITIVE_NOTIFICATIONS"] ?: 0) + 1
                            }
                            AppOpModeEnforcer.Status.GRANTED -> {
                                actionable++
                                if (sensitiveOutcome.uidConflictFixed) uidConflictsFixed++
                                breakdown["RECEIVE_SENSITIVE_NOTIFICATIONS"] =
                                    (breakdown["RECEIVE_SENSITIVE_NOTIFICATIONS"] ?: 0) + 1
                            }
                            AppOpModeEnforcer.Status.FAILED -> {
                                failed++
                                if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                    errors.add(
                                        "${ownerApp.packageName} | RECEIVE_SENSITIVE_NOTIFICATIONS -> " +
                                            sensitiveOutcome.errorMessage,
                                    )
                                }
                            }
                        }
                    }
                }

                completedWork++
                onProgress(userId, completedWork, totalWork)
            }

            for (app in dndCandidates) {
                if (context.isCancelled()) break
                val hasPolicyAccess = runCatching {
                    notificationGateway.isNotificationPolicyAccessGranted(app.packageName, userId)
                }.getOrDefault(false)

                if (hasPolicyAccess) {
                    alreadyClean++
                } else if (dryRun) {
                    actionable++
                    breakdown["DND_POLICY_ACCESS"] = (breakdown["DND_POLICY_ACCESS"] ?: 0) + 1
                } else {
                    runCatching {
                        notificationGateway.setNotificationPolicyAccessGranted(app.packageName, userId, true)
                    }.onSuccess {
                        actionable++
                        breakdown["DND_POLICY_ACCESS"] = (breakdown["DND_POLICY_ACCESS"] ?: 0) + 1
                    }.onFailure { err ->
                        failed++
                        if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                            errors.add("${app.packageName} (DND) -> ${err.javaClass.simpleName}: ${err.message}")
                        }
                    }
                }

                completedWork++
                onProgress(userId, completedWork, totalWork)
            }

            if (installedListeners.isEmpty() && dndCandidates.isEmpty()) {
                onProgress(userId, 1, 1)
            }

            userResults.add(
                StageUserMetrics(
                    userId = userId,
                    packagesEvaluated = packages.size,
                    actionableCount = actionable,
                    alreadyCleanCount = alreadyClean,
                    uidConflictsFixedCount = uidConflictsFixed,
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
