package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.EnhancedConfirmationGateway

/**
 * Stage 7: Clears Android 15+ Enhanced Confirmation Mode restrictions and grants backing AppOp
 * ACCESS_RESTRICTED_SETTINGS across API 33-37+.
 */
class RestrictedSettingsStage(
    private val enhancedConfirmationGateway: EnhancedConfirmationGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.RESTRICTED_SETTINGS

    /** Audits or clears Restricted Settings and Enhanced Confirmation Mode locks across targeted users. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val dryRun = context.config.dryRun
        val ecmSupported = enhancedConfirmationGateway.isSupported()
        val restrictedOp = context.findOpCodeByName(RESTRICTED_SETTINGS_KEY)

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            val userId = pass.userId
            pass.forEachPackage { app ->
                if (!UidClassifier.isAppUid(app.uid)) {
                    metrics.skipped()
                    return@forEachPackage
                }
                val subject = "${app.packageName} (ECM)"

                // 1. Android 15+ Enhanced Confirmation Mode. A null state is a read that failed and was counted;
                // such a package gets no further verdict from the restriction side.
                val restricted: Boolean? = if (ecmSupported) {
                    metrics.read(subject) { isRestricted(app.packageName, userId) }
                } else {
                    false
                }
                var clearProblem: String? = null
                if (restricted == true) {
                    if (dryRun) {
                        metrics.actionable(ECM_KEY)
                    } else {
                        clearProblem = gatewayCall {
                            enhancedConfirmationGateway.clearRestriction(app.packageName, userId)
                        }.exceptionOrNull()?.let(::describeError)
                    }
                }

                // 2. Backing AppOp ACCESS_RESTRICTED_SETTINGS. Only a package known to be unrestricted is clean
                // when the op is allowed; for the others the restriction side has already spoken.
                val unrestricted = restricted == false
                if (restrictedOp != null) {
                    val outcome = context.appOps.ensureAllowed(restrictedOp, app)
                    if (unrestricted || outcome.status != AppOpModeEnforcer.Status.ALREADY_ALLOWED) {
                        metrics.record(outcome, app.packageName, RESTRICTED_SETTINGS_KEY)
                    }
                } else if (unrestricted) {
                    metrics.clean()
                }

                // 3. The restriction counts as cleared once a fresh read, taken after both changes, says so.
                if (restricted == true && !dryRun) {
                    val stillRestricted = metrics.read(subject) { isRestricted(app.packageName, userId) }
                        ?: return@forEachPackage
                    if (stillRestricted) {
                        val detail = clearProblem?.let { " ($it)" }.orEmpty()
                        metrics.fail("${app.packageName} remained ECM restricted$detail")
                    } else {
                        metrics.actionable(ECM_KEY)
                    }
                }
            }
        }
    }

    private fun isRestricted(packageName: String, userId: Int): Boolean =
        enhancedConfirmationGateway.isRestricted(
            packageName = packageName,
            settingIdentifier = PermissionFlagConstants.ECM_PROBE_SETTING_NOTIFICATION_ACCESS,
            userId = userId,
        )

    companion object {
        /** Breakdown key for packages whose Enhanced Confirmation restriction was or would be cleared. */
        const val ECM_KEY: String = "ECM_RESTRICTION"

        /** Breakdown key and op name of the restricted-settings access op. */
        const val RESTRICTED_SETTINGS_KEY: String = "ACCESS_RESTRICTED_SETTINGS"
    }
}
