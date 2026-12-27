package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.core.HyperOsSwitches
import io.github.suddenbook.permgrant.core.HyperOsUsers
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.ProtectedProcessGuard
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.MediaAccessGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * HyperOS only: Audits or allows the per-app switches HyperOS adds to Android's permissions, and lifts the limits it
 * keeps behind permissions that are already granted.
 *
 * It runs after the runtime permissions and the AppOps, because it builds on what those have granted.
 *
 * @param enforcingOps the switches whose op the stage for runtime permissions opens along with a permission, by that
 * permission. While that stage is on, they are settled and counted there.
 */
class HyperOsPermissionStage(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val appOpsGateway: AppOpsGateway,
    private val mediaAccessGateway: MediaAccessGateway,
    private val enforcingOps: Map<String, HyperOsSwitch> = emptyMap(),
) : PermissionStage {
    override val stageId: StageId = StageId.HYPEROS_PERMISSIONS

    /** Executes the audit or the grant of every switch that concerns a package, for each targeted user. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val includeSensitive = context.config.stages.includeSensitiveHyperOsSwitches
        val switches = HyperOsSwitches.PERMISSIONS.filter { switch ->
            (includeSensitive || !switch.isSensitive) && appOpsGateway.isVendorOp(switch.opCode)
        }
        val declineFlags = switches.mapNotNullTo(HashSet()) { it.declinedBy }
        val limitedOps = context.appOpsCatalog.filter { descriptor ->
            descriptor.isCanonicalForPermission &&
                descriptor.permission in HyperOsSwitches.SEPARATELY_LIMITED_PERMISSIONS
        }

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            pass.forEachPackage { app ->
                if (!ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(app)) {
                    metrics.skipped()
                    return@forEachPackage
                }
                if (switches.isEmpty()) {
                    metrics.skipped(OPS_UNKNOWN_KEY)
                } else {
                    allowSwitches(context, app, switches, declineFlags, metrics)
                }
                widenNarrowedOps(context, app, metrics)
                liftLimitsUnderGrants(context, app, limitedOps, metrics)
            }
        }
    }

    private fun allowSwitches(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        switches: List<HyperOsSwitch>,
        declineFlags: Set<String>,
        metrics: StageMetricsBuilder,
    ) {
        // Null after a failed read, which is counted. What an app is able to decline is then left as it is.
        val declined = metrics.read("${app.packageName} (manifest flags)") {
            packageGateway.readManifestFlags(app.packageName, declineFlags, app.userId)
        }
        var openedFolders = false
        for (switch in switches) {
            if (!switch.concerns(app)) continue
            if (switch.declinedBy != null) {
                if (declined == null) continue
                if (switch.declinedBy in declined) {
                    metrics.skipped(DECLINED_BY_APP_KEY)
                    continue
                }
            }
            if (isLeftToItsPermission(context, app, switch, metrics)) continue
            val outcome = context.appOps.ensureAllowed(switch.opCode, app)
            metrics.record(outcome, app.packageName, switch.name)
            if (switch.hidesFolders && outcome.status == AppOpModeEnforcer.Status.GRANTED) openedFolders = true
        }
        if (openedFolders) showOpenedFolders(app, metrics)
    }

    /**
     * Tells whether a switch is left as it is here because its op belongs to a permission of the app, and counts it
     * unless the stage for runtime permissions does.
     *
     * That stage opens the op along with the permission. A fixed permission it leaves alone, and the op with it. Where
     * such a permission is granted, the op is opened here, because the app gets nothing without it. Where it is denied,
     * the op stays closed, because it alone would give the app what it is denied.
     */
    private fun isLeftToItsPermission(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        switch: HyperOsSwitch,
        metrics: StageMetricsBuilder,
    ): Boolean {
        val permission = enforcingOps.entries.firstOrNull { it.value == switch }?.key ?: return false
        if (permission !in app.requestedPermissions) return false
        val subject = "${app.packageName} | ${switch.name}"
        val flags = metrics.read(subject) {
            if (!permissionGateway.isDangerousPermission(permission)) return false
            permissionGateway.getPermissionFlags(app.packageName, permission, app.userId)
        } ?: return true
        val isCountedThere = context.config.stages.runtimePermissions
        if ((flags and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) == 0) return isCountedThere
        val state = metrics.read(subject) {
            packageGateway.checkPermission(permission, app.packageName, app.userId)
        } ?: return true
        if (state == PermissionFlagConstants.PERMISSION_GRANTED) return false
        if (!isCountedThere) metrics.skipped(RuntimePermissionStage.fixedKeyOf(flags))
        return true
    }

    /**
     * Has the media storage forget that it refused an app. Dual apps are never remembered. Where the notice is not
     * taken, the folders are open all the same, but an app that was refused before finds that out after a restart.
     */
    private fun showOpenedFolders(app: InstalledAppDescriptor, metrics: StageMetricsBuilder) {
        if (app.userId == HyperOsUsers.DUAL_APPS) return
        val noticed = gatewayCall { mediaAccessGateway.refreshHiddenFolders(app.packageName, app.userId) }
        if (noticed.isFailure) metrics.skipped(FOLDERS_OPEN_AFTER_RESTART_KEY)
    }

    /** Gives ops back their full reach that HyperOS cut down. One that is open already is not worth counting. */
    private fun widenNarrowedOps(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        metrics: StageMetricsBuilder,
    ) {
        for (narrowed in HyperOsSwitches.NARROWED_OPS) {
            val opCode = context.findOpCodeByName(narrowed.opName) ?: continue
            val mode = metrics.read("${app.packageName} | ${narrowed.opName}") {
                context.appOps.currentMode(opCode, app)
            } ?: continue
            val isOpen = mode == PermissionFlagConstants.MODE_ALLOWED ||
                (narrowed.staysLimitedToOpenApps && mode == PermissionFlagConstants.MODE_FOREGROUND)
            if (isOpen) continue
            if (!app.hasDedicatedUid) {
                metrics.skipped(SHARED_UID_KEY)
                continue
            }
            allowUnlessRestricted(context, app, opCode, narrowed.opName, metrics)
        }
    }

    /** Raises ops that stayed limited although the app holds the runtime permission behind them. */
    private fun liftLimitsUnderGrants(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        limitedOps: List<AppOpDescriptor>,
        metrics: StageMetricsBuilder,
    ) {
        for (descriptor in limitedOps) {
            val permission = descriptor.permission ?: continue
            if (permission !in app.requestedPermissions) continue
            val state = metrics.read("${app.packageName} | $permission") {
                packageGateway.checkPermission(permission, app.packageName, app.userId)
            }
            if (state != PermissionFlagConstants.PERMISSION_GRANTED) continue
            val isHeldByUid = metrics.read("${app.packageName} | ${descriptor.opName}") {
                isHeldBySharedUid(context, descriptor.opCode, app)
            } ?: continue
            if (isHeldByUid) {
                metrics.skipped(SHARED_UID_KEY)
                continue
            }
            allowUnlessRestricted(context, app, descriptor.opCode, descriptor.opName, metrics)
        }
    }

    /**
     * Tells whether a limit is stored for the whole uid of an app that shares it with others. It outweighs whatever is
     * stored for the app alone, and lifting it would reach the other packages.
     */
    private fun isHeldBySharedUid(context: StageExecutionContext, opCode: Int, app: InstalledAppDescriptor): Boolean {
        if (app.hasDedicatedUid) return false
        val mode = context.appOps.currentMode(opCode, app)
        return mode != PermissionFlagConstants.MODE_ALLOWED &&
            appOpsGateway.getUidOpModes(app.uid, intArrayOf(opCode))?.get(opCode) == mode
    }

    /**
     * Allows one of Android's own ops, whose permission the app holds if there is one, unless a restriction of the
     * whole user closes it. HyperOS's ops know no such restrictions. A stored limit can hide a restriction until it is
     * gone, so an attempt that failed is looked at once more.
     */
    private fun allowUnlessRestricted(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        opCode: Int,
        opName: String,
        metrics: StageMetricsBuilder,
    ) {
        fun isRestricted(): Boolean? = metrics.read("${app.packageName} | $opName") {
            isClosedByRestriction(context, opCode, app)
        }

        if (isRestricted() ?: return) {
            metrics.skipped(USER_RESTRICTION_KEY)
            return
        }
        val outcome = context.appOps.ensureAllowedUnderGrant(opCode, app)
        val wasHidden = outcome.status == AppOpModeEnforcer.Status.FAILED && (isRestricted() ?: return)
        if (wasHidden) {
            metrics.skipped(USER_RESTRICTION_KEY)
        } else {
            metrics.record(outcome, app.packageName, opName)
        }
    }

    /**
     * Tells whether an op is in a closed mode that is stored nowhere. Then a restriction of the whole user closes it,
     * such as the ban on calls and messages for additional users, and no mode opens it.
     */
    private fun isClosedByRestriction(
        context: StageExecutionContext,
        opCode: Int,
        app: InstalledAppDescriptor,
    ): Boolean {
        val mode = context.appOps.currentMode(opCode, app)
        if (mode == PermissionFlagConstants.MODE_ALLOWED) return false
        val opCodes = intArrayOf(opCode)
        val uidModes = appOpsGateway.getUidOpModes(app.uid, opCodes) ?: return false
        val packageModes = appOpsGateway.getPackageOpModes(app.uid, app.packageName, opCodes) ?: return false
        return mode !in uidModes.values && mode !in packageModes.values
    }

    companion object {
        /** Breakdown key for packages on a build that does not say which ops HyperOS added to it. */
        const val OPS_UNKNOWN_KEY: String = "HYPEROS_OPS_UNKNOWN"

        /** Breakdown key for switches an app turns down in its manifest. */
        const val DECLINED_BY_APP_KEY: String = "DECLINED_BY_APP"

        /** Breakdown key for ops that apply to a whole uid and were left alone because several packages share it. */
        const val SHARED_UID_KEY: String = "SHARED_UID"

        /** Breakdown key for ops a restriction of the whole user keeps closed. */
        const val USER_RESTRICTION_KEY: String = "USER_RESTRICTION"

        /** Breakdown key for apps that see folders opened to them only after the next restart. */
        const val FOLDERS_OPEN_AFTER_RESTART_KEY: String = "FOLDERS_OPEN_AFTER_RESTART"
    }
}
