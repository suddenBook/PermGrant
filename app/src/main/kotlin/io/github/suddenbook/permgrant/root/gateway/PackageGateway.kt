package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor

/**
 * Abstraction over SystemServer package queries for installed packages, permission state, and services.
 */
interface PackageGateway {
    /** Enumerates installed packages and their declared manifest permissions for one user profile. */
    fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor>

    /** Checks whether a package currently holds a given permission in a user profile. */
    fun checkPermission(permissionName: String, packageName: String, userId: Int): Int

    /** Discovers installed NotificationListenerService components available for a user profile. */
    fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor>

    /** Lists the packages the platform finds a launch intent for, those with a launcher entry or an info activity. */
    fun queryLaunchablePackages(userId: Int): Set<String>

    /** Picks from the given names those a package's manifest declares as meta-data with the value true. */
    fun readManifestFlags(packageName: String, flagNames: Set<String>, userId: Int): Set<String>

    /** Whether a package's manifest declares meta-data of this name for the application, whatever its value. */
    fun declaresMetaData(packageName: String, name: String, userId: Int): Boolean
}
