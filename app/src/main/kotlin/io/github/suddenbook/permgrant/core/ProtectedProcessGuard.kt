package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor

/**
 * Evaluates safety boundaries protecting PermGrant itself, core OS UIDs, and persistent processes.
 */
object ProtectedProcessGuard {
    /** Checks whether a package matches PermGrant's own package identifier so self-mutation is blocked. */
    fun isSelfPackage(packageName: String, selfPackageName: String?): Boolean =
        !selfPackageName.isNullOrBlank() && packageName == selfPackageName

    /** Checks whether a package runs under a core OS UID (< 10000) or carries FLAG_PERSISTENT. */
    fun isCoreOrPersistent(app: InstalledAppDescriptor): Boolean =
        !UidClassifier.isAppUid(app.uid) || app.isPersistent

    /**
     * Determines whether a package may safely receive undeclared permission-less or opt-in hazardous AppOps.
     *
     * Core OS UIDs (such as system, phone, and networkstack) and persistent processes are excluded
     * because altering storage or system-level AppOps on them can trigger killUid and crash SystemServer.
     */
    fun canReceiveUndeclaredOrHazardousAppOps(app: InstalledAppDescriptor): Boolean =
        UidClassifier.isAppUid(app.uid) && !app.isPersistent
}
