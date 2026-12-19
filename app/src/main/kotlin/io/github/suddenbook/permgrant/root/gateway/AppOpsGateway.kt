package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.AppOpDescriptor

/**
 * Abstraction over AppOpsManager table discovery and IAppOpsService mode inspection/mutation.
 */
interface AppOpsGateway {
    /** Discovers all AppOps defined by the running Android build dynamically at runtime. */
    fun discoverAppOps(): List<AppOpDescriptor>

    /** Checks the effective AppOps mode for an operation on a package and UID. */
    fun checkOperation(opCode: Int, uid: Int, packageName: String): Int

    /** Checks the raw stored AppOps mode without collapsing MODE_FOREGROUND into MODE_IGNORED for background UIDs. */
    fun checkOperationRaw(opCode: Int, uid: Int, packageName: String): Int =
        checkOperation(opCode, uid, packageName)

    /** Sets the package-level AppOps mode for an operation. */
    fun setMode(opCode: Int, uid: Int, packageName: String, mode: Int)

    /** Sets the UID-level AppOps mode for an operation (use only on dedicated single-package UIDs). */
    fun setUidMode(opCode: Int, uid: Int, mode: Int)
}
