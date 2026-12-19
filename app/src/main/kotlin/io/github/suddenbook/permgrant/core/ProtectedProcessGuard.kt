package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * Evaluates safety boundaries protecting PermGrant itself, core OS UIDs, and persistent processes.
 */
object ProtectedProcessGuard {
    /**
     * Checks whether a package matches PermGrant's own package identifier so self-mutation is blocked.
     *
     * @param packageName Candidate Android package name (shape: scalar String, units: package name).
     * @param selfPackageName PermGrant's own package name or null when unspecified (shape: nullable scalar String, units: package name).
     * @return True when the package is PermGrant itself (shape: scalar Boolean, units: flag).
     */
    fun isSelfPackage(packageName: String, selfPackageName: String?): Boolean =
        !selfPackageName.isNullOrBlank() && packageName == selfPackageName

    /**
     * Checks whether a package runs under a core OS UID (< 10000) or carries FLAG_PERSISTENT.
     *
     * @param app Installed package descriptor to inspect (shape: scalar InstalledAppDescriptor, units: package metadata).
     * @return True when the process is a core OS daemon or persistent system process (shape: scalar Boolean, units: flag).
     */
    fun isCoreOrPersistent(app: InstalledAppDescriptor): Boolean =
        !UidClassifier.isAppUid(app.uid) || app.isPersistent

    /**
     * Determines whether a package may safely receive undeclared permission-less or opt-in hazardous AppOps.
     *
     * Core OS UIDs (such as system, phone, and networkstack) and persistent processes are excluded
     * because altering storage or system-level AppOps on them can trigger killUid and crash SystemServer.
     *
     * @param app Installed package descriptor to evaluate (shape: scalar InstalledAppDescriptor, units: package metadata).
     * @return True only for regular non-persistent application UIDs (shape: scalar Boolean, units: flag).
     */
    fun canReceiveUndeclaredOrHazardousAppOps(app: InstalledAppDescriptor): Boolean =
        UidClassifier.isAppUid(app.uid) && !app.isPersistent
}
