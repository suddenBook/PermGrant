package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway

/**
 * One run's access to AppOps modes. It audits or enforces MODE_ALLOWED and writes nothing but ALLOWED on the way
 * there, because an intermediate DEFAULT, IGNORED or ERRORED can get the app killed or its permissions flagged as
 * revoked. Ops whose mode follows a runtime permission are never written, except by [ensureAllowedUnderGrant], and
 * nothing is written in an audit.
 */
class AppOpModeEnforcer(
    private val appOpsGateway: AppOpsGateway,
    private val dryRun: Boolean,
    private val followsPermission: (opCode: Int) -> Boolean,
    private val modeReader: AppOpModeReader = AppOpModeReader(appOpsGateway),
) {
    /** What an audit or an enforcement found or did for one op of one package. */
    data class Outcome(
        val status: Status,
        val uidConflictFixed: Boolean = false,
        val lastMode: Int? = null,
        val errorMessage: String? = null,
    ) {
        /** True when the op is allowed now, or would be after a grant run. */
        val endsAllowed: Boolean
            get() = status == Status.ALREADY_ALLOWED || status == Status.WOULD_GRANT || status == Status.GRANTED
    }

    /** Result state of an [Outcome]. */
    enum class Status {
        ALREADY_ALLOWED,
        WOULD_GRANT,
        GRANTED,
        FOLLOWS_PERMISSION,
        FAILED,
    }

    /** Ensures an op evaluates to MODE_ALLOWED for an app, or reports why it is left as it is. */
    fun ensureAllowed(opCode: Int, app: InstalledAppDescriptor): Outcome = allow(opCode, app, followsPermission)

    /**
     * Ensures MODE_ALLOWED for an op whose runtime permission the app already holds. Android derives the mode from
     * the permission, so there is nothing to write; a platform that stores a limit of its own on top needs this.
     */
    fun ensureAllowedUnderGrant(opCode: Int, app: InstalledAppDescriptor): Outcome = allow(opCode, app) { false }

    /**
     * Brings back an op that a stale mode blocks although the op is allowed by default. Foreground-only access
     * counts as restored, because that is how the platform expresses some grants.
     */
    fun restoreAllowed(opCode: Int, app: InstalledAppDescriptor): Outcome {
        if (followsPermission(opCode)) return Outcome(Status.FOLLOWS_PERMISSION)
        return grant(opCode, app, modeBefore = null) { mode ->
            mode == PermissionFlagConstants.MODE_ALLOWED || mode == PermissionFlagConstants.MODE_FOREGROUND
        }
    }

    /** Reads the mode an op currently evaluates to for an app, from the run's batch snapshot where that is enough. */
    fun currentMode(opCode: Int, app: InstalledAppDescriptor): Int = modeReader.read(opCode, app)

    /**
     * Sets MODE_IGNORED at package level. Only an op with inverted meaning, where being ignored is the goal, has
     * any business here.
     */
    fun setPackageModeIgnored(opCode: Int, app: InstalledAppDescriptor) {
        check(!dryRun) { "an audit must not write AppOps modes" }
        check(!followsPermission(opCode)) { "op $opCode follows a runtime permission and must not be written" }
        modeReader.onModeWritten(app.uid)
        appOpsGateway.setMode(opCode, app.uid, app.packageName, PermissionFlagConstants.MODE_IGNORED)
    }

    private inline fun allow(
        opCode: Int,
        app: InstalledAppDescriptor,
        isLeftToPermission: (opCode: Int) -> Boolean,
    ): Outcome {
        val current = gatewayCall { currentMode(opCode, app) }.getOrElse { error ->
            return Outcome(Status.FAILED, errorMessage = "mode could not be read: ${describeError(error)}")
        }
        if (current == PermissionFlagConstants.MODE_ALLOWED) return Outcome(Status.ALREADY_ALLOWED, lastMode = current)
        if (isLeftToPermission(opCode)) return Outcome(Status.FOLLOWS_PERMISSION, lastMode = current)
        return grant(opCode, app, current) { mode -> mode == PermissionFlagConstants.MODE_ALLOWED }
    }

    private inline fun grant(
        opCode: Int,
        app: InstalledAppDescriptor,
        modeBefore: Int?,
        isSatisfied: (mode: Int) -> Boolean,
    ): Outcome {
        if (dryRun) return Outcome(Status.WOULD_GRANT, lastMode = modeBefore)

        // A write makes the snapshot of the uid stale, and what a write achieved is always asked from the platform.
        modeReader.onModeWritten(app.uid)
        var uidModeWritten = false
        val mode = gatewayCall {
            appOpsGateway.setMode(opCode, app.uid, app.packageName, PermissionFlagConstants.MODE_ALLOWED)
            var readBack = appOpsGateway.checkOperationRaw(opCode, app.uid, app.packageName)
            if (!isSatisfied(readBack) && app.hasDedicatedUid) {
                appOpsGateway.setUidMode(opCode, app.uid, PermissionFlagConstants.MODE_ALLOWED)
                uidModeWritten = true
                readBack = appOpsGateway.checkOperationRaw(opCode, app.uid, app.packageName)
            }
            readBack
        }.getOrElse { error ->
            return Outcome(Status.FAILED, lastMode = modeBefore, errorMessage = describeError(error))
        }

        if (isSatisfied(mode)) {
            return Outcome(Status.GRANTED, uidConflictFixed = uidModeWritten, lastMode = mode)
        }
        val uidNote = if (app.hasDedicatedUid) "" else "; the uid is shared, so its uid-level mode was left alone"
        return Outcome(
            status = Status.FAILED,
            lastMode = mode,
            errorMessage = "mode stayed at $mode after writing ALLOWED; a user restriction or suspension may be " +
                "forcing it$uidNote",
        )
    }
}
