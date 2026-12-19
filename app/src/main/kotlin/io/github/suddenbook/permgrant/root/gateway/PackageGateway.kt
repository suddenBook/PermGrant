package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor

/**
 * Abstraction over SystemServer package queries for installed packages, UID ownership, and services.
 */
interface PackageGateway {
    /** Enumerates installed packages and their declared manifest permissions for one user profile. */
    fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor>

    /** Checks whether a package currently holds a given permission in a user profile. */
    fun checkPermission(permissionName: String, packageName: String, userId: Int): Int

    /** Lists all packages sharing a given effective multi-user Linux UID. */
    fun getPackagesForUid(uid: Int): List<String>

    /** Discovers installed NotificationListenerService components available for a user profile. */
    fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor>
}
