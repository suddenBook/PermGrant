package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.core.computePermissionGrantOrder
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/**
 * Stage 1: Audits or grants all declared dangerous runtime permissions, allowlists restricted
 * permissions when needed, and clears blocking or transient permission flags.
 *
 * The platform ignores some grants without an error, so every grant and flag change is read back before it is
 * counted, and permissions fixed by the system or by device policy are left exactly as they are. So is the one to post
 * notifications for an app whose notifications the user hides.
 *
 * @param enforcingOps for permissions that do nothing by themselves on the running build, the switch whose op decides
 * instead. Core OS uids are let through without it. An app that declines the switch in its manifest gets the permission
 * alone, because the platform closes the op again and the app has no use for either.
 */
class RuntimePermissionStage(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val enforcingOps: Map<String, HyperOsSwitch> = emptyMap(),
) : PermissionStage {
    override val stageId: StageId = StageId.RUNTIME_PERMISSIONS

    /** Executes runtime permission auditing or granting across every targeted Android user profile. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult = context.runStage(stageId, onProgress) { pass ->
        pass.forEachPackage { app ->
            for (permission in dangerousPermissionsOf(app, pass.metrics)) {
                auditOrGrant(context, app, permission, pass.userId, pass.metrics)
            }
        }
    }

    /** Lists the dangerous permissions a package requests, in grant order; a failed lookup is counted and left out. */
    private fun dangerousPermissionsOf(app: InstalledAppDescriptor, metrics: StageMetricsBuilder): List<String> =
        app.requestedPermissions
            .filter { permission ->
                metrics.read("${app.packageName} | $permission") {
                    permissionGateway.isDangerousPermission(permission)
                } ?: false
            }
            .sortedBy(::computePermissionGrantOrder)

    private fun auditOrGrant(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        permission: String,
        userId: Int,
        metrics: StageMetricsBuilder,
    ) {
        if (app.hasHiddenNotifications && permission == PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS) {
            metrics.skipped(NotificationStage.HIDDEN_KEY)
            return
        }
        val subject = "${app.packageName} | $permission"
        val granted = metrics.read(subject) { isGranted(app, permission, userId) } ?: return
        val flags = metrics.read(subject) { readFlags(app, permission, userId) } ?: return

        if ((flags and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) != 0) {
            if (granted) metrics.clean() else metrics.skipped(fixedKeyOf(flags))
            return
        }
        val blockingFlags = flags and PermissionFlagConstants.CLEAR_BLOCKING_FLAGS
        val opensOp = openEnforcingOp(context, app, permission, metrics) ?: return
        if (granted && blockingFlags == 0 && !opensOp) {
            metrics.clean()
            return
        }
        val key = if (granted && blockingFlags == 0) ENFORCED_BY_OP_KEY else null
        if (context.config.dryRun) {
            metrics.actionable(key)
            if (blockingFlags != 0) metrics.flagsCleared()
            return
        }

        var changed = opensOp
        var currentFlags = flags
        if (!granted) {
            if (!grantAndVerify(app, permission, userId, flags, metrics)) return
            changed = true
            currentFlags = metrics.read(subject) { readFlags(app, permission, userId) } ?: run {
                metrics.actionable()
                return
            }
        }
        if (clearBlockingFlags(app, permission, userId, currentFlags, metrics)) changed = true
        if (changed) metrics.actionable(key)
    }

    /**
     * Opens the op that enforces a permission, if there is one, and tells whether it was closed. Null when it stays
     * closed or cannot be judged. That is counted as the outcome of the permission, because granting it without the op
     * would end the app's requests and still give it nothing.
     */
    private fun openEnforcingOp(
        context: StageExecutionContext,
        app: InstalledAppDescriptor,
        permission: String,
        metrics: StageMetricsBuilder,
    ): Boolean? {
        val switch = enforcingOps[permission]?.takeIf { UidClassifier.isAppUid(app.uid) } ?: return false
        val subject = "${app.packageName} | $permission"
        val declined = metrics.read(subject) {
            packageGateway.readManifestFlags(app.packageName, setOfNotNull(switch.declinedBy), app.userId)
        } ?: return null
        if (declined.isNotEmpty()) return false

        val outcome = context.appOps.ensureAllowed(switch.opCode, app)
        if (!outcome.endsAllowed) {
            metrics.fail("$subject -> the op that enforces it stays closed: ${outcome.errorMessage}")
            return null
        }
        return outcome.status != AppOpModeEnforcer.Status.ALREADY_ALLOWED
    }

    /**
     * Grants a permission and confirms through a fresh check that it stuck. A restricted permission is allowlisted
     * first when its flags say so, or after a grant that had no effect.
     */
    private fun grantAndVerify(
        app: InstalledAppDescriptor,
        permission: String,
        userId: Int,
        flags: Int,
        metrics: StageMetricsBuilder,
    ): Boolean {
        val subject = "${app.packageName} | $permission"
        val problems = LinkedHashSet<String>()
        var allowlistTried = false
        var allowlisted = false
        if ((flags and PermissionFlagConstants.FLAG_PERMISSION_APPLY_RESTRICTION) != 0) {
            allowlisted = allowlist(app, permission, userId, problems)
            allowlistTried = true
        }

        while (true) {
            gatewayCall { permissionGateway.grantRuntimePermission(app.packageName, permission, userId) }
                .onFailure { error -> problems.add("grant: ${describeError(error)}") }
            val granted = metrics.read(subject) { isGranted(app, permission, userId) } ?: return false
            if (granted) {
                if (allowlisted) metrics.allowlisted()
                return true
            }
            if (allowlistTried) break
            allowlisted = allowlist(app, permission, userId, problems)
            allowlistTried = true
        }

        if (allowlisted) problems.add("the permission was allowlisted and stays so")
        val detail = if (problems.isEmpty()) "" else " (${problems.joinToString("; ")})"
        metrics.fail("$subject -> grant had no effect$detail")
        return false
    }

    /** Exempts a restricted permission through the system allowlist, or the installer allowlist as a fallback. */
    private fun allowlist(
        app: InstalledAppDescriptor,
        permission: String,
        userId: Int,
        problems: MutableSet<String>,
    ): Boolean {
        for (allowlistFlag in ALLOWLIST_FLAGS) {
            val added = gatewayCall {
                permissionGateway.addAllowlistedRestrictedPermission(
                    packageName = app.packageName,
                    permissionName = permission,
                    whitelistFlags = allowlistFlag,
                    userId = userId,
                )
            }.getOrElse { error ->
                problems.add("allowlist: ${describeError(error)}")
                false
            }
            if (added) return true
        }
        return false
    }

    /** Clears the blocking flags still set and confirms it by reading them back; true when they are gone. */
    private fun clearBlockingFlags(
        app: InstalledAppDescriptor,
        permission: String,
        userId: Int,
        flags: Int,
        metrics: StageMetricsBuilder,
    ): Boolean {
        if ((flags and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) != 0) return false
        val flagsToClear = flags and PermissionFlagConstants.CLEAR_BLOCKING_FLAGS
        if (flagsToClear == 0) return false

        val subject = "${app.packageName} | $permission"
        val written = metrics.write(subject) {
            permissionGateway.updatePermissionFlags(
                packageName = app.packageName,
                permissionName = permission,
                flagMask = flagsToClear,
                flagValues = 0,
                userId = userId,
            )
        }
        if (!written) return false
        val flagsAfter = metrics.read(subject) { readFlags(app, permission, userId) } ?: return false
        val stillSet = flagsAfter and flagsToClear
        if (stillSet != 0) {
            metrics.fail("$subject -> flags 0x${stillSet.toString(HEX_RADIX)} stayed set after clearing them")
            return false
        }
        metrics.flagsCleared()
        return true
    }

    private fun isGranted(app: InstalledAppDescriptor, permission: String, userId: Int): Boolean {
        val state = packageGateway.checkPermission(permission, app.packageName, userId)
        return state == PermissionFlagConstants.PERMISSION_GRANTED
    }

    private fun readFlags(app: InstalledAppDescriptor, permission: String, userId: Int): Int =
        permissionGateway.getPermissionFlags(app.packageName, permission, userId)

    companion object {
        /** Breakdown key for ungranted permissions the system itself pinned. */
        const val SYSTEM_FIXED_KEY: String = "SYSTEM_FIXED"

        /** Breakdown key for ungranted permissions a device policy pinned. */
        const val POLICY_FIXED_KEY: String = "POLICY_FIXED"

        /** Breakdown key for permissions that were granted while the op that enforces them was closed. */
        const val ENFORCED_BY_OP_KEY: String = "ENFORCED_BY_OP"

        /** Names the breakdown key for an ungranted permission by the flags that say who pinned it. */
        internal fun fixedKeyOf(flags: Int): String {
            val pinnedByPolicy = (flags and PermissionFlagConstants.FLAG_PERMISSION_POLICY_FIXED) != 0
            return if (pinnedByPolicy) POLICY_FIXED_KEY else SYSTEM_FIXED_KEY
        }

        private const val HEX_RADIX: Int = 16

        private val ALLOWLIST_FLAGS: List<Int> = listOf(
            PermissionFlagConstants.FLAG_PERMISSION_WHITELIST_SYSTEM,
            PermissionFlagConstants.FLAG_PERMISSION_WHITELIST_INSTALLER,
        )
    }
}
