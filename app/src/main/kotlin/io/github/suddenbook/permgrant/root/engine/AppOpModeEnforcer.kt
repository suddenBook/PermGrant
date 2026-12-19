package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway

/**
 * Reusable single-op AppOps enforcer supporting dry-run audit and dedicated-UID conflict recovery.
 */
object AppOpModeEnforcer {
    /** Outcome returned after auditing or enforcing MODE_ALLOWED on one package AppOp. */
    data class Outcome(
        val status: Status,
        val uidConflictFixed: Boolean = false,
        val finalMode: Int = PermissionFlagConstants.MODE_ALLOWED,
        val errorMessage: String? = null,
    )

    /** Result state produced by [ensureAllowed]. */
    enum class Status {
        ALREADY_ALLOWED,
        WOULD_GRANT,
        GRANTED,
        FAILED,
    }

    /** Ensures an AppOp evaluates to MODE_ALLOWED, resolving blocking UID modes on dedicated UIDs. */
    fun ensureAllowed(
        appOpsGateway: AppOpsGateway,
        opCode: Int,
        uid: Int,
        packageName: String,
        dedicatedUid: Boolean,
        dryRun: Boolean,
    ): Outcome {
        val currentMode = runCatching {
            appOpsGateway.checkOperationRaw(opCode, uid, packageName)
        }.getOrElse { error ->
            return Outcome(
                status = Status.FAILED,
                finalMode = -1,
                errorMessage = "checkOperationRaw failed: ${error.javaClass.simpleName}: ${error.message}",
            )
        }

        if (currentMode == PermissionFlagConstants.MODE_ALLOWED) {
            return Outcome(status = Status.ALREADY_ALLOWED, finalMode = currentMode)
        }
        if (dryRun) {
            return Outcome(status = Status.WOULD_GRANT, finalMode = currentMode)
        }

        return try {
            appOpsGateway.setMode(opCode, uid, packageName, PermissionFlagConstants.MODE_ALLOWED)
            var afterMode = appOpsGateway.checkOperationRaw(opCode, uid, packageName)
            var uidFixed = false

            if (afterMode != PermissionFlagConstants.MODE_ALLOWED && dedicatedUid) {
                appOpsGateway.setUidMode(opCode, uid, PermissionFlagConstants.MODE_DEFAULT)
                afterMode = appOpsGateway.checkOperationRaw(opCode, uid, packageName)
                if (afterMode != PermissionFlagConstants.MODE_ALLOWED) {
                    appOpsGateway.setUidMode(opCode, uid, PermissionFlagConstants.MODE_ALLOWED)
                    afterMode = appOpsGateway.checkOperationRaw(opCode, uid, packageName)
                }
                if (afterMode == PermissionFlagConstants.MODE_ALLOWED) {
                    uidFixed = true
                }
            }

            if (afterMode == PermissionFlagConstants.MODE_ALLOWED) {
                Outcome(status = Status.GRANTED, uidConflictFixed = uidFixed, finalMode = afterMode)
            } else {
                Outcome(
                    status = Status.FAILED,
                    finalMode = afterMode,
                    errorMessage = "mode remained $afterMode (dedicatedUid=$dedicatedUid)",
                )
            }
        } catch (t: Throwable) {
            Outcome(
                status = Status.FAILED,
                finalMode = currentMode,
                errorMessage = "${t.javaClass.simpleName}: ${t.message}",
            )
        }
    }
}
