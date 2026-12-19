package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.HibernationGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * Stage 6: Exempts packages from "Manage app if unused" (auto-revoke), applies inverted AppOp
 * AUTO_REVOKE_PERMISSIONS_IF_UNUSED = MODE_IGNORED fallback, un-hibernates packages, and grants
 * SYSTEM_EXEMPT_FROM_HIBERNATION where supported.
 */
class AutoRevokeHibernationStage(
    private val permissionGateway: PermissionGateway,
    private val hibernationGateway: HibernationGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.AUTO_REVOKE_HIBERNATION

    /** Audits or disables unused-app permission revocation and hibernation across targeted users. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val dryRun = context.config.dryRun
        val autoRevokeOp = context.findOpCodeByName("AUTO_REVOKE_PERMISSIONS_IF_UNUSED")
        val exemptHibernationOp = context.findOpCodeByName(EXEMPT_FROM_HIBERNATION_KEY)

        // Global hibernation is one device-wide state per package, settled with the first user that has the package.
        val globallySettled = HashSet<String>()

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            val userId = pass.userId
            pass.forEachPackage { app ->
                // Core OS uids are exempt from auto-revoke and hibernation by design.
                if (!UidClassifier.isAppUid(app.uid)) {
                    metrics.skipped()
                    return@forEachPackage
                }

                exemptFromAutoRevoke(context, app, userId, autoRevokeOp, metrics)

                wakeIfHibernating(
                    subject = "${app.packageName} (unhibernate user)",
                    key = UNHIBERNATE_USER_KEY,
                    dryRun = dryRun,
                    metrics = metrics,
                    isHibernating = { hibernationGateway.isHibernatingForUser(app.packageName, userId) },
                    wake = { hibernationGateway.setHibernatingForUser(app.packageName, userId, false) },
                )
                if (globallySettled.add(app.packageName)) {
                    wakeIfHibernating(
                        subject = "${app.packageName} (unhibernate global)",
                        key = UNHIBERNATE_GLOBAL_KEY,
                        dryRun = dryRun,
                        metrics = metrics,
                        isHibernating = { hibernationGateway.isHibernatingGlobally(app.packageName) },
                        wake = { hibernationGateway.setHibernatingGlobally(app.packageName, false) },
                    )
                }

                if (exemptHibernationOp != null) {
                    metrics.record(
                        outcome = context.appOps.ensureAllowed(exemptHibernationOp, app),
                        packageName = app.packageName,
                        opName = EXEMPT_FROM_HIBERNATION_KEY,
                    )
                }
            }
        }
    }

    /**
     * Exempts a package from auto-revoke through the permission service and, when that leaves it unexempted,
     * through the op behind it, whose MODE_IGNORED means "exempt". The outcome is what a fresh read reports.
     */
    private fun exemptFromAutoRevoke(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        userId: Int,
        autoRevokeOp: Int?,
        metrics: StageMetricsBuilder,
    ) {
        val subject = "${app.packageName} (auto-revoke)"
        val exempted = metrics.read(subject) { permissionGateway.isAutoRevokeExempted(app.packageName, userId) }
            ?: return
        if (exempted) {
            metrics.clean()
            return
        }
        if (context.config.dryRun) {
            metrics.actionable(AUTO_REVOKE_EXEMPT_KEY)
            return
        }

        val problems = ArrayList<String>()
        gatewayCall { permissionGateway.setAutoRevokeExempted(app.packageName, true, userId) }
            .onSuccess { accepted -> if (!accepted) problems.add("the permission service declined") }
            .onFailure { error -> problems.add(describeError(error)) }
        var exemptedNow = metrics.read(subject) { permissionGateway.isAutoRevokeExempted(app.packageName, userId) }
            ?: return
        if (!exemptedNow && autoRevokeOp != null) {
            gatewayCall { context.appOps.setPackageModeIgnored(autoRevokeOp, app) }
                .onFailure { error -> problems.add(describeError(error)) }
            exemptedNow = metrics.read(subject) { permissionGateway.isAutoRevokeExempted(app.packageName, userId) }
                ?: return
        }

        if (exemptedNow) {
            metrics.actionable(AUTO_REVOKE_EXEMPT_KEY)
        } else {
            val detail = if (problems.isEmpty()) "" else " (${problems.joinToString("; ")})"
            metrics.fail("${app.packageName} (uid=${app.uid}) remained not auto-revoke exempted$detail")
        }
    }

    /** Wakes a hibernating package and counts it once a fresh read shows it awake. */
    private inline fun wakeIfHibernating(
        subject: String,
        key: String,
        dryRun: Boolean,
        metrics: StageMetricsBuilder,
        isHibernating: () -> Boolean,
        wake: () -> Unit,
    ) {
        val hibernating = metrics.read(subject, isHibernating) ?: return
        if (!hibernating) return
        if (dryRun) {
            metrics.actionable(key)
            return
        }
        if (!metrics.write(subject, wake)) return
        val stillHibernating = metrics.read(subject, isHibernating) ?: return
        if (stillHibernating) {
            metrics.fail("$subject -> still hibernating after the change")
        } else {
            metrics.actionable(key)
        }
    }

    companion object {
        /** Breakdown key for packages that were or would be exempted from auto-revoke. */
        const val AUTO_REVOKE_EXEMPT_KEY: String = "AUTO_REVOKE_EXEMPT"

        /** Breakdown key for packages woken for one user. */
        const val UNHIBERNATE_USER_KEY: String = "UNHIBERNATE_USER"

        /** Breakdown key for packages woken device-wide. */
        const val UNHIBERNATE_GLOBAL_KEY: String = "UNHIBERNATE_GLOBAL"

        /** Breakdown key and op name of the hibernation exemption. */
        const val EXEMPT_FROM_HIBERNATION_KEY: String = "SYSTEM_EXEMPT_FROM_HIBERNATION"
    }
}
