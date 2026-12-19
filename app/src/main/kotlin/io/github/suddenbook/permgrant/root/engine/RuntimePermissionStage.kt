package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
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
 * counted, and permissions fixed by the system or by device policy are left exactly as they are.
 */
class RuntimePermissionStage(
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.RUNTIME_PERMISSIONS

    /** Executes runtime permission auditing or granting across every targeted Android user profile. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult = context.runStage(stageId, onProgress) { pass ->
        pass.forEachPackage { app ->
            for (permission in dangerousPermissionsOf(app, pass.metrics)) {
                auditOrGrant(app, permission, pass.userId, context.config.dryRun, pass.metrics)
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
        app: InstalledAppDescriptor,
        permission: String,
        userId: Int,
        dryRun: Boolean,
        metrics: StageMetricsBuilder,
    ) {
        val subject = "${app.packageName} | $permission"
        val granted = metrics.read(subject) { isGranted(app, permission, userId) } ?: return
        val flags = metrics.read(subject) { readFlags(app, permission, userId) } ?: return

        if ((flags and PermissionFlagConstants.FIXED_PERMISSION_FLAGS) != 0) {
            if (granted) metrics.clean() else metrics.skipped(fixedKeyOf(flags))
            return
        }
        val blockingFlags = flags and PermissionFlagConstants.CLEAR_BLOCKING_FLAGS
        if (granted && blockingFlags == 0) {
            metrics.clean()
            return
        }
        if (dryRun) {
            metrics.actionable()
            if (blockingFlags != 0) metrics.flagsCleared()
            return
        }

        var changed = false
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
        if (changed) metrics.actionable()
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

    private fun fixedKeyOf(flags: Int): String {
        val pinnedByPolicy = (flags and PermissionFlagConstants.FLAG_PERMISSION_POLICY_FIXED) != 0
        return if (pinnedByPolicy) POLICY_FIXED_KEY else SYSTEM_FIXED_KEY
    }

    companion object {
        /** Breakdown key for ungranted permissions the system itself pinned. */
        const val SYSTEM_FIXED_KEY: String = "SYSTEM_FIXED"

        /** Breakdown key for ungranted permissions a device policy pinned. */
        const val POLICY_FIXED_KEY: String = "POLICY_FIXED"

        private const val HEX_RADIX: Int = 16

        private val ALLOWLIST_FLAGS: List<Int> = listOf(
            PermissionFlagConstants.FLAG_PERMISSION_WHITELIST_SYSTEM,
            PermissionFlagConstants.FLAG_PERMISSION_WHITELIST_INSTALLER,
        )
    }
}
