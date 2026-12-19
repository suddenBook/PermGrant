package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor

/**
 * Abstraction over INotificationManager for posting notifications, notification listeners, and DND access.
 */
interface NotificationGateway {
    /**
     * Checks whether notifications are enabled for a package instance.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @return True when notifications are enabled (shape: scalar Boolean, units: flag).
     */
    fun areNotificationsEnabledForPackage(packageName: String, uid: Int): Boolean

    /**
     * Enables or disables notification posting for a package instance.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param enabled Desired enabled state (shape: scalar Boolean, units: flag).
     */
    fun setNotificationsEnabledForPackage(packageName: String, uid: Int, enabled: Boolean)

    /**
     * Lists currently enabled NotificationListenerService components for one user profile.
     *
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return Set of enabled listener components (shape: set of [K] ServiceComponentDescriptor, units: service components).
     */
    fun getEnabledNotificationListeners(userId: Int): Set<ServiceComponentDescriptor>

    /**
     * Grants or revokes NotificationListenerService access for a component and user profile.
     *
     * @param component Target listener component descriptor (shape: scalar ServiceComponentDescriptor, units: service component).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param granted Desired grant state (shape: scalar Boolean, units: flag).
     */
    fun setNotificationListenerAccessGranted(
        component: ServiceComponentDescriptor,
        userId: Int,
        granted: Boolean,
    )

    /**
     * Checks whether a package holds Do Not Disturb / Notification Policy access for a user.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @return True when DND policy access is granted (shape: scalar Boolean, units: flag).
     */
    fun isNotificationPolicyAccessGranted(packageName: String, userId: Int): Boolean

    /**
     * Grants or revokes Do Not Disturb / Notification Policy access for a package and user.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param granted Desired grant state (shape: scalar Boolean, units: flag).
     */
    fun setNotificationPolicyAccessGranted(packageName: String, userId: Int, granted: Boolean)
}
