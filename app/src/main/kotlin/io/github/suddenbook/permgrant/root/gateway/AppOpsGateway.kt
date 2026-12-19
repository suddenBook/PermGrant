package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.AppOpDescriptor

/**
 * Abstraction over AppOpsManager table discovery and IAppOpsService mode inspection/mutation.
 */
interface AppOpsGateway {
    /**
     * Discovers all AppOps defined by the running Android build dynamically at runtime.
     *
     * @return Complete list of AppOp metadata descriptors ordered by opCode (shape: [N] AppOpDescriptor, units: op catalog).
     */
    fun discoverAppOps(): List<AppOpDescriptor>

    /**
     * Checks the effective AppOps mode for an operation on a package and UID.
     *
     * @param opCode Numeric AppOp code (shape: scalar Int, units: AppOp code).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @return Effective AppOpsManager.MODE_* constant (shape: scalar Int, units: AppOps mode enum).
     */
    fun checkOperation(opCode: Int, uid: Int, packageName: String): Int

    /**
     * Checks the raw stored AppOps mode without collapsing MODE_FOREGROUND into MODE_IGNORED for background UIDs.
     *
     * @param opCode Numeric AppOp code (shape: scalar Int, units: AppOp code).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @return Raw stored AppOpsManager.MODE_* constant (shape: scalar Int, units: AppOps mode enum).
     */
    fun checkOperationRaw(opCode: Int, uid: Int, packageName: String): Int =
        checkOperation(opCode, uid, packageName)

    /**
     * Sets the package-level AppOps mode for an operation.
     *
     * @param opCode Numeric AppOp code (shape: scalar Int, units: AppOp code).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param mode Target AppOpsManager.MODE_* constant (shape: scalar Int, units: AppOps mode enum).
     */
    fun setMode(opCode: Int, uid: Int, packageName: String, mode: Int)

    /**
     * Sets the UID-level AppOps mode for an operation (use only on dedicated single-package UIDs).
     *
     * @param opCode Numeric AppOp code (shape: scalar Int, units: AppOp code).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param mode Target AppOpsManager.MODE_* constant (shape: scalar Int, units: AppOps mode enum).
     */
    fun setUidMode(opCode: Int, uid: Int, mode: Int)
}
