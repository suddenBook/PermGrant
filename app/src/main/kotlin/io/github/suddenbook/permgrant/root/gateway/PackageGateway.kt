package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor

/**
 * Abstraction over SystemServer package queries for installed packages, UID ownership, and services.
 */
interface PackageGateway {
    /**
     * Enumerates installed packages and their declared manifest permissions for one user profile.
     *
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Installed package descriptors for the user (shape: [N] InstalledAppDescriptor, units: packages).
     */
    fun getInstalledPackages(userId: Int): List<InstalledAppDescriptor>

    /**
     * Checks whether a package currently holds a given permission in a user profile.
     *
     * @param permissionName Fully qualified Android permission name (shape: scalar String, units: permission identifier).
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return PackageManager.PERMISSION_GRANTED (0) or PERMISSION_DENIED (-1) (shape: scalar Int, units: permission result code).
     */
    fun checkPermission(permissionName: String, packageName: String, userId: Int): Int

    /**
     * Lists all packages sharing a given effective multi-user Linux UID.
     *
     * @param uid Effective Android Linux UID (shape: scalar Int, units: Android UID).
     * @return Package names assigned to the UID (shape: [K] Strings, units: package names).
     */
    fun getPackagesForUid(uid: Int): List<String>

    /**
     * Discovers installed NotificationListenerService components available for a user profile.
     *
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Service component descriptors implementing NotificationListenerService (shape: [M] ServiceComponentDescriptor, units: service components).
     */
    fun queryNotificationListenerServices(userId: Int): List<ServiceComponentDescriptor>
}
