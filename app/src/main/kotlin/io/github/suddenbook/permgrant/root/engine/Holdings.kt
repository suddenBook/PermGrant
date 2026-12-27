package io.github.suddenbook.permgrant.root.engine

import android.os.Build
import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.core.HyperOsSwitches
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.ProtectedProcessGuard
import io.github.suddenbook.permgrant.core.computePermissionGrantOrder
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/** One thing HyperOS can take from an app. */
internal sealed interface Holding {
    /** What a report calls it. */
    val name: String

    /** Number of the record that keeps it; null when it has none of its own. */
    val recordNumber: Int?

    /** A runtime permission the app holds. */
    data class Permission(val permission: String) : Holding {
        override val name: String get() = permission.substringAfterLast('.')
        override val recordNumber: Int? get() = HyperOsRuntimePermissions.RECORD_NUMBERS[permission]
    }

    /** An op that is open for the app. */
    data class OpenOp(
        val opCode: Int,
        override val name: String,
        override val recordNumber: Int?,
        /** The runtime permission the op belongs to, whose record keeps both. */
        val permission: String? = null,
        /** True when HyperOS offers no app more than the time it is open, so that this much counts as open. */
        val staysLimitedToOpenApps: Boolean = false,
    ) : Holding
}

/** What an app holds of the things HyperOS can take from it, the runtime permissions first. */
internal class Holdings(val app: InstalledAppDescriptor, val items: List<Holding>) {
    /** Numbers of the records that keep all of it. */
    val numbers: Set<Int> = items.mapNotNullTo(LinkedHashSet()) { it.recordNumber }

    val hasPermissions: Boolean = items.any { it is Holding.Permission }

    /** Names what the records with these numbers stand for with this app. */
    fun namesOf(numbers: Set<Int>): Set<String> =
        items.filter { it.recordNumber in numbers }.mapTo(LinkedHashSet()) { it.name }
}

/**
 * Knows what the apps of a run hold, notices what is gone and gives it back.
 *
 * HyperOS closes the op behind a permission along with it, and for some permissions the op stays closed when the
 * permission returns. So a permission is given back together with its op, unless the op was closed before and no stage
 * of the run opens it.
 */
internal class HoldingsKeeper(
    private val context: StageExecutionContext,
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val appOpsGateway: AppOpsGateway,
    private val platformGateway: HyperOsPlatformGateway,
) {
    private val stages = context.config.stages

    private val switches: List<HyperOsSwitch> = (HyperOsSwitches.PERMISSIONS + HyperOsSwitches.AUTO_START)
        .filter { it.recordNumber != null && appOpsGateway.isVendorOp(it.opCode) }

    /** The ops that HyperOS can keep closed under a granted permission, by that permission. */
    private val opsBehindPermissions: Map<String?, AppOpDescriptor> = context.appOpsCatalog
        .filter { it.isCanonicalForPermission && it.permission in HyperOsSwitches.SEPARATELY_LIMITED_PERMISSIONS }
        .associateBy { it.permission }

    /**
     * Lists what an app holds and, in an audit, what it is about to receive. In a grant run it should have received all
     * that by now, so whatever is gone again is given back first.
     */
    fun read(app: InstalledAppDescriptor): Holdings {
        val declined = packageGateway.readManifestFlags(
            packageName = app.packageName,
            flagNames = switches.mapNotNullTo(HashSet()) { it.declinedBy },
            userId = app.userId,
        )
        val permissions = listPermissions(app)
        val ops = listSwitches(app, switches.filter { it.concerns(app) && it.declinedBy !in declined }) +
            listSpecialAccess(app) + listNarrowedOps(app)
        return withCompanions(
            app = app,
            permissions = permissions,
            ops = ops.filter { op ->
                !platformGateway.isInternational || op.recordNumber in HyperOsSwitches.INTERNATIONAL_RECORDS
            },
        )
    }

    /** Lists the same for an app from which HyperOS takes nothing but autostart. */
    fun readAutostart(app: InstalledAppDescriptor): Holdings =
        withCompanions(app, permissions = emptyList(), ops = listSwitches(app, listOf(HyperOsSwitches.AUTO_START)))

    /**
     * Finds out what is gone. The platform is asked and not the snapshot of the run, which does not know what HyperOS
     * changed. A question without an answer counts as a loss, because to give back what is there changes nothing.
     */
    fun findLost(holdings: Holdings): Set<Holding> = holdings.items.filterNotTo(LinkedHashSet()) { holding ->
        gatewayCall { isThere(holdings.app, holding) }.getOrDefault(false)
    }

    /** Allows again what an app has lost. Whether that worked shows in another look. */
    fun giveBack(app: InstalledAppDescriptor, lost: Set<Holding>) {
        // The modes the run read before are not true any more.
        context.opModes.onModeWritten(app.uid)
        for (holding in lost) {
            gatewayCall {
                when (holding) {
                    is Holding.Permission -> grantAgain(app, holding.permission)
                    is Holding.OpenOp -> openAgain(app, holding)
                }
            }
        }
    }

    private fun isThere(app: InstalledAppDescriptor, holding: Holding): Boolean = when (holding) {
        is Holding.Permission -> isHeld(app, holding.permission)
        is Holding.OpenOp -> {
            val mode = appOpsGateway.checkOperationRaw(holding.opCode, app.uid, app.packageName)
            mode == PermissionFlagConstants.MODE_ALLOWED ||
                (holding.staysLimitedToOpenApps && mode == PermissionFlagConstants.MODE_FOREGROUND)
        }
    }

    /**
     * International builds leave runtime permissions to Android, so none is at risk there. The one to post notifications
     * is not held on to for an app whose notifications the user hides, because it is meant to lose it.
     */
    private fun listPermissions(app: InstalledAppDescriptor): List<Holding.Permission> {
        if (platformGateway.isInternational) return emptyList()
        return app.requestedPermissions
            .filterNot { permission -> permission == NOTIFICATIONS && app.hasHiddenNotifications }
            .filter { permission ->
                permission in HyperOsRuntimePermissions.RECORD_NUMBERS ||
                    permissionGateway.isDangerousPermission(permission)
            }
            .sortedBy(::computePermissionGrantOrder)
            .filter { permission -> isHeld(app, permission) || receives(app, permission) }
            .map(Holding::Permission)
    }

    /**
     * Whether the run grants a permission the app does not hold. A grant run should have done so by now, so there it is
     * repeated. A permission that cannot be granted is left out, because the stage for them has reported it. Android
     * also grants the one to post notifications when notifications are switched on.
     */
    private fun receives(app: InstalledAppDescriptor, permission: String): Boolean {
        val isGrantedByRun = stages.runtimePermissions || (permission == NOTIFICATIONS && stages.notifications)
        if (!isGrantedByRun || isFixed(app, permission)) return false
        return context.config.dryRun || inTwoAttempts { grantAgain(app, permission) }
    }

    /**
     * Tries a second time what did not work, because HyperOS may have taken it back in the moment before the check.
     * What is given up here is missing from the record as well as from the report.
     */
    private inline fun inTwoAttempts(allow: () -> Boolean): Boolean = allow() || allow()

    /** Lists those of the given switches that are open for an app. */
    private fun listSwitches(app: InstalledAppDescriptor, candidates: List<HyperOsSwitch>): List<Holding.OpenOp> =
        candidates
            .filter { switch ->
                val isMeantToBeOpen = when {
                    switch == HyperOsSwitches.AUTO_START -> stages.hyperOsAutostart
                    switch.isSensitive && !stages.includeSensitiveHyperOsSwitches -> false
                    else -> receivesSwitches(app) && !isDeniedForGood(app, switch)
                }
                isOpen(app, switch.opCode, isMeantToBeOpen)
            }
            .map { switch -> Holding.OpenOp(switch.opCode, switch.name, switch.recordNumber) }

    private fun listSpecialAccess(app: InstalledAppDescriptor): List<Holding.OpenOp> =
        HyperOsSwitches.SPECIAL_ACCESS_RECORDS
            .filterKeys { name -> "android.permission.$name" in app.requestedPermissions }
            .mapNotNull { (name, number) ->
                context.findOpCodeByName(name)
                    ?.takeIf { opCode -> isOpen(app, opCode, stages.appOps) }
                    ?.let { opCode -> Holding.OpenOp(opCode, name, number) }
            }

    /** Lists the ops HyperOS narrows. What it limits to open apps itself stays as it is and needs no record. */
    private fun listNarrowedOps(app: InstalledAppDescriptor): List<Holding.OpenOp> {
        if (!app.hasDedicatedUid) return emptyList()
        return HyperOsSwitches.NARROWED_OPS.mapNotNull { narrowed ->
            val opCode = context.findOpCodeByName(narrowed.opName) ?: return@mapNotNull null
            val isAtItsLimit = narrowed.staysLimitedToOpenApps &&
                context.appOps.currentMode(opCode, app) == PermissionFlagConstants.MODE_FOREGROUND
            if (isAtItsLimit || !isOpen(app, opCode, receivesSwitches(app))) return@mapNotNull null
            Holding.OpenOp(
                opCode = opCode,
                name = narrowed.opName,
                recordNumber = narrowed.recordNumber,
                staysLimitedToOpenApps = narrowed.staysLimitedToOpenApps,
            )
        }
    }

    /**
     * Adds the open ops that HyperOS closes along with what is listed. They have no record of their own, so an audit
     * has no use for them.
     */
    private fun withCompanions(
        app: InstalledAppDescriptor,
        permissions: List<Holding.Permission>,
        ops: List<Holding.OpenOp>,
    ): Holdings {
        if (context.config.dryRun) return Holdings(app, permissions + ops)
        val companions = buildList {
            if (ops.any { it.opCode == HyperOsSwitches.AUTO_START.opCode }) addAll(listAutostartDisplay(app))
            if (ops.any { it.recordNumber == BACKGROUND_WINDOWS_RECORD }) addAll(listFullScreenAccess(app))
            addAll(listOpsBehind(app, permissions))
        }
        return Holdings(app, permissions + ops + companions)
    }

    /** Lists what the autostart switch on screen shows. Most preinstalled apps have no such switch. */
    private fun listAutostartDisplay(app: InstalledAppDescriptor): List<Holding.OpenOp> {
        val display = HyperOsSwitches.AUTO_START_DISPLAY
        val hasSwitchOnScreen = !app.isSystemApp || platformGateway.restrictsAutostart(app.packageName)
        if (!hasSwitchOnScreen || !appOpsGateway.isVendorOp(display.opCode)) return emptyList()
        if (!isOpen(app, display.opCode, stages.hyperOsAutostart)) return emptyList()
        return listOf(Holding.OpenOp(display.opCode, display.name, recordNumber = null))
    }

    /** Lists the access to notifications that fill the screen, which goes with windows from the background. */
    private fun listFullScreenAccess(app: InstalledAppDescriptor): List<Holding.OpenOp> {
        if ("android.permission.$FULL_SCREEN_ACCESS" !in app.requestedPermissions) return emptyList()
        val opCode = context.findOpCodeByName(FULL_SCREEN_ACCESS) ?: return emptyList()
        if (!isOpen(app, opCode, stages.appOps)) return emptyList()
        return listOf(Holding.OpenOp(opCode, FULL_SCREEN_ACCESS, recordNumber = null))
    }

    private fun listOpsBehind(
        app: InstalledAppDescriptor,
        permissions: List<Holding.Permission>,
    ): List<Holding.OpenOp> = permissions
        .mapNotNull { opsBehindPermissions[it.permission] }
        .filter { op -> isOpen(app, op.opCode, isMeantToBeOpen = false) }
        .map { op -> Holding.OpenOp(op.opCode, op.opName, recordNumber = null, permission = op.permission) }

    /** Whether the run opens HyperOS's own switches for an app and lifts limits. Persistent processes are left out. */
    private fun receivesSwitches(app: InstalledAppDescriptor): Boolean =
        stages.hyperOsPermissions && ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(app)

    /** Whether the op of a switch would give an app what the system or a policy denies it for good. */
    private fun isDeniedForGood(app: InstalledAppDescriptor, switch: HyperOsSwitch): Boolean {
        val permission = HyperOsRuntimePermissions.ENFORCING_OPS.entries.firstOrNull { it.value == switch }?.key
        return permission != null && permission in app.requestedPermissions &&
            isFixed(app, permission) && !isGranted(app, permission)
    }

    /** Whether an op is open. One that is meant to be is opened again if it is not, or in an audit counted as open. */
    private fun isOpen(app: InstalledAppDescriptor, opCode: Int, isMeantToBeOpen: Boolean): Boolean =
        context.appOps.currentMode(opCode, app) == PermissionFlagConstants.MODE_ALLOWED ||
            (isMeantToBeOpen && inTwoAttempts { context.appOps.ensureAllowed(opCode, app).endsAllowed })

    /**
     * Grants a permission the way the stages of the run do, together with the op HyperOS closes along with it, and tells
     * whether the app holds it then. An op that no stage opens is left to its own holding, if it was open at all.
     */
    private fun grantAgain(app: InstalledAppDescriptor, permission: String): Boolean {
        if (!openEnforcingOp(app, permission)) return false
        gatewayCall { permissionGateway.grantRuntimePermission(app.packageName, permission, app.userId) }
        if (!isGranted(app, permission)) return false
        val blockingFlags = flagsOf(app, permission) and PermissionFlagConstants.CLEAR_BLOCKING_FLAGS
        if (blockingFlags != 0) {
            permissionGateway.updatePermissionFlags(app.packageName, permission, blockingFlags, 0, app.userId)
        }
        if (receivesSwitches(app)) {
            opsBehindPermissions[permission]?.let { op -> context.appOps.ensureAllowedUnderGrant(op.opCode, app) }
        }
        return isHeld(app, permission)
    }

    /**
     * Opens the op without which a permission gives an app nothing, and tells whether the permission may be granted.
     * An app that declines the op in its manifest gets the permission alone.
     */
    private fun openEnforcingOp(app: InstalledAppDescriptor, permission: String): Boolean {
        val switch = HyperOsRuntimePermissions.ENFORCING_OPS[permission]
            ?.takeIf { stages.runtimePermissions || receivesSwitches(app) }
            ?.takeIf { appOpsGateway.isVendorOp(it.opCode) }
            ?: return true
        val declined = packageGateway.readManifestFlags(app.packageName, setOfNotNull(switch.declinedBy), app.userId)
        return declined.isNotEmpty() || context.appOps.ensureAllowed(switch.opCode, app).endsAllowed
    }

    private fun openAgain(app: InstalledAppDescriptor, op: Holding.OpenOp) {
        when {
            op.permission == null -> context.appOps.ensureAllowed(op.opCode, app)
            isHeld(app, op.permission) -> context.appOps.ensureAllowedUnderGrant(op.opCode, app)
        }
    }

    /** Whether an app holds a permission. From an app older than runtime permissions a flag alone takes it back. */
    private fun isHeld(app: InstalledAppDescriptor, permission: String): Boolean {
        if (!isGranted(app, permission)) return false
        return app.targetSdkVersion >= Build.VERSION_CODES.M ||
            flagsOf(app, permission) and PermissionFlagConstants.FLAG_PERMISSION_REVOKED_COMPAT == 0
    }

    private fun isGranted(app: InstalledAppDescriptor, permission: String): Boolean =
        packageGateway.checkPermission(permission, app.packageName, app.userId) ==
            PermissionFlagConstants.PERMISSION_GRANTED

    private fun isFixed(app: InstalledAppDescriptor, permission: String): Boolean =
        flagsOf(app, permission) and PermissionFlagConstants.FIXED_PERMISSION_FLAGS != 0

    private fun flagsOf(app: InstalledAppDescriptor, permission: String): Int =
        permissionGateway.getPermissionFlags(app.packageName, permission, app.userId)

    private companion object {
        /** Number of the record for windows opened from the background. */
        const val BACKGROUND_WINDOWS_RECORD = 56

        const val NOTIFICATIONS = PermissionFlagConstants.PERMISSION_POST_NOTIFICATIONS

        /** Name of the op and of the permission for notifications that fill the screen. */
        const val FULL_SCREEN_ACCESS = "USE_FULL_SCREEN_INTENT"
    }
}
