package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.AppOpSafetyClassifier
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.ProtectedProcessGuard
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.AppOpSafetyTier
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.PackageGateway

/**
 * Stage 2: Audits or grants manifest-declared special AppOps, fixes stale ignored/errored normal
 * ops, and optionally grants safe undeclared or opt-in hazardous AppOps under the 3-tier safety policy.
 *
 * Ops whose mode follows a runtime permission are not part of this stage: the permission stage settles them.
 * Core OS uids are not touched at all.
 */
class AppOpsStage(
    private val packageGateway: PackageGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.APP_OPS

    /** Executes AppOps auditing or enforcement across every targeted user profile. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val includeHazardous = context.config.stages.includeHazardousAppOps
        val tiers = context.appOpsCatalog.associateWith { descriptor ->
            AppOpSafetyClassifier.classify(descriptor, context.appOpsByCode)
        }
        val writableOps = context.appOpsCatalog.filter { descriptor -> !context.followsPermission(descriptor.opCode) }
        val declaredOpsByPermission = groupDeclaredOpsByPermission(writableOps, tiers)
        val undeclaredOps = selectUndeclaredOps(
            candidates = writableOps,
            tiers = tiers,
            includeUndeclared = context.config.stages.includeUndeclaredAppOps,
            includeHazardous = includeHazardous,
        )

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            pass.forEachPackage { app ->
                if (!UidClassifier.isAppUid(app.uid)) {
                    metrics.skipped()
                    return@forEachPackage
                }
                val evaluatedSwitchOps = HashSet<Int>()

                // Ops backed by a permission the package declares.
                for (permission in app.requestedPermissions) {
                    for (descriptor in declaredOpsByPermission[permission].orEmpty()) {
                        val tier = tiers.getValue(descriptor)
                        if (tier == AppOpSafetyTier.HAZARDOUS_OPT_IN && !includeHazardous) continue
                        if (!evaluatedSwitchOps.add(descriptor.switchOp)) continue

                        if (tier == AppOpSafetyTier.NORMAL_DEFAULT_ALLOW) {
                            restoreStaleDefaultAllowedOp(context, pass, app, descriptor, permission)
                        } else {
                            metrics.record(
                                outcome = context.appOps.ensureAllowed(descriptor.opCode, app),
                                packageName = app.packageName,
                                opName = descriptor.opName,
                            )
                        }
                    }
                }

                // Ops without a permission; persistent processes never receive these.
                if (undeclaredOps.isNotEmpty()) {
                    if (!ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(app)) {
                        metrics.skipped()
                    } else {
                        for (descriptor in undeclaredOps) {
                            if (!AppOpSafetyClassifier.isApplicableToPackage(descriptor, app)) continue
                            if (!evaluatedSwitchOps.add(descriptor.switchOp)) continue
                            metrics.record(
                                outcome = context.appOps.ensureAllowed(descriptor.opCode, app),
                                packageName = app.packageName,
                                opName = descriptor.opName,
                            )
                        }
                    }
                }
            }
        }
    }

    /** Indexes the grantable permission-backed ops by the permission a manifest has to declare for them. */
    private fun groupDeclaredOpsByPermission(
        candidates: List<AppOpDescriptor>,
        tiers: Map<AppOpDescriptor, AppOpSafetyTier>,
    ): Map<String, List<AppOpDescriptor>> {
        val byPermission = HashMap<String, MutableList<AppOpDescriptor>>()
        for (descriptor in candidates) {
            if (tiers[descriptor] == AppOpSafetyTier.HARD_BLOCKED) continue
            if (AppOpSafetyClassifier.isOwnedByDedicatedStage(descriptor.opName)) continue
            val permission = descriptor.permission ?: continue
            byPermission.getOrPut(permission) { ArrayList() }.add(descriptor)
        }
        return byPermission
    }

    /** Pre-computes deduplicated candidate undeclared AppOps governed by the safety tier toggles. */
    private fun selectUndeclaredOps(
        candidates: List<AppOpDescriptor>,
        tiers: Map<AppOpDescriptor, AppOpSafetyTier>,
        includeUndeclared: Boolean,
        includeHazardous: Boolean,
    ): List<AppOpDescriptor> {
        if (!includeUndeclared && !includeHazardous) return emptyList()
        val seenSwitchOps = HashSet<Int>()
        val selected = ArrayList<AppOpDescriptor>()
        for (descriptor in candidates) {
            val tier = tiers[descriptor] ?: continue
            val eligible = AppOpSafetyClassifier.isEligibleForUndeclaredGrant(
                descriptor = descriptor,
                tier = tier,
                includeUndeclared = includeUndeclared,
                includeHazardous = includeHazardous,
            )
            if (eligible && seenSwitchOps.add(descriptor.switchOp)) {
                selected.add(descriptor)
            }
        }
        return selected
    }

    /**
     * Repairs a default-allowed op that a stale IGNORED or ERRORED mode blocks although the package holds the
     * permission behind it, and behind the op it switches on.
     */
    private fun restoreStaleDefaultAllowedOp(
        context: StageExecutionContext,
        pass: StageUserPass,
        app: InstalledAppDescriptor,
        descriptor: AppOpDescriptor,
        permission: String,
    ) {
        val metrics = pass.metrics
        val subject = "${app.packageName} | ${descriptor.opName}"
        val mode = metrics.read(subject) { context.appOps.currentMode(descriptor.opCode, app) } ?: return
        if (mode != PermissionFlagConstants.MODE_IGNORED && mode != PermissionFlagConstants.MODE_ERRORED) {
            metrics.clean()
            return
        }

        val switchPermission = context.appOpsByCode[descriptor.switchOp]?.permission?.takeIf { it.isNotBlank() }
        for (governingPermission in setOfNotNull(permission, switchPermission)) {
            val granted = metrics.read(subject) {
                packageGateway.checkPermission(governingPermission, app.packageName, pass.userId) ==
                    PermissionFlagConstants.PERMISSION_GRANTED
            } ?: return
            if (!granted) {
                metrics.skipped(PERMISSION_NOT_GRANTED_KEY)
                return
            }
        }

        metrics.record(
            outcome = context.appOps.restoreAllowed(descriptor.opCode, app),
            packageName = app.packageName,
            opName = descriptor.opName,
        )
    }

    companion object {
        /** Breakdown key for blocked default-allowed ops left alone because their permission is not held. */
        const val PERMISSION_NOT_GRANTED_KEY: String = "PERMISSION_NOT_GRANTED"
    }
}
