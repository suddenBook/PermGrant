package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.ServiceComponentDescriptor

/**
 * Abstraction over INotificationManager for posting notifications, notification listeners, and DND access.
 */
interface NotificationGateway {
    /** Checks whether notifications are enabled for a package instance. */
    fun areNotificationsEnabledForPackage(packageName: String, uid: Int): Boolean

    /** Enables or disables notification posting for a package instance. */
    fun setNotificationsEnabledForPackage(packageName: String, uid: Int, enabled: Boolean)

    /** Lists currently enabled NotificationListenerService components for one user profile. */
    fun getEnabledNotificationListeners(userId: Int): Set<ServiceComponentDescriptor>

    /** Grants or revokes NotificationListenerService access for a component and user profile. */
    fun setNotificationListenerAccessGranted(
        component: ServiceComponentDescriptor,
        userId: Int,
        granted: Boolean,
    )

    /**
     * Reads who holds Do Not Disturb / Notification Policy access right now. One read serves every package and
     * user of a pass, so callers ask again only after they changed something.
     */
    fun readNotificationPolicyAccess(): NotificationPolicyAccess

    /** Grants or revokes Do Not Disturb / Notification Policy access for a package and user. */
    fun setNotificationPolicyAccessGranted(packageName: String, userId: Int, granted: Boolean)
}
