package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.AppOpDescriptor

/**
 * Abstraction over AppOpsManager table discovery and IAppOpsService mode inspection/mutation.
 */
interface AppOpsGateway {
    /** Discovers all AppOps defined by the running Android build dynamically at runtime. */
    fun discoverAppOps(): List<AppOpDescriptor>

    /**
     * Tells whether HyperOS added an op with this number to the running build. Its ops lie far above the range that
     * [discoverAppOps] enumerates, every version has added some, and a number the build does not have must never reach
     * the AppOps service.
     */
    fun isVendorOp(opCode: Int): Boolean

    /** Checks the effective AppOps mode for an operation on a package and UID. */
    fun checkOperation(opCode: Int, uid: Int, packageName: String): Int

    /** Checks the raw stored AppOps mode without collapsing MODE_FOREGROUND into MODE_IGNORED for background UIDs. */
    fun checkOperationRaw(opCode: Int, uid: Int, packageName: String): Int =
        checkOperation(opCode, uid, packageName)

    /** Sets the package-level AppOps mode for an operation. */
    fun setMode(opCode: Int, uid: Int, packageName: String, mode: Int)

    /** Sets the UID-level AppOps mode for an operation (use only on dedicated single-package UIDs). */
    fun setUidMode(opCode: Int, uid: Int, mode: Int)

    /**
     * Reads in one call the uid-level modes the platform holds for a uid among the given ops; an op without an
     * entry has none. Null means the batch read is unavailable or failed.
     */
    fun getUidOpModes(uid: Int, opCodes: IntArray): Map<Int, Int>? = null

    /**
     * Reads in one call the package-level modes stored for a package among the given ops; an op without an entry
     * has none. Null means the batch read is unavailable or failed.
     */
    fun getPackageOpModes(uid: Int, packageName: String, opCodes: IntArray): Map<Int, Int>? = null
}
