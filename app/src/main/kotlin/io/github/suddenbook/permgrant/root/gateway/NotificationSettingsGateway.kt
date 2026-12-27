package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor

/** Abstraction over Android's own notification settings, as far as the filter of HyperOS works on top of them. */
interface NotificationSettingsGateway {
    /** Names the user whose SystemUI shows the notifications of a profile; null for a user that is no profile. */
    fun parentOf(userId: Int): Int?

    /** Lists the channels an app has created so far. */
    fun listChannels(packageName: String, uid: Int): List<NotificationChannelDescriptor>

    /**
     * Lists the channels that Xiaomi's push service keeps under its own name on behalf of the given packages, by
     * package. For HyperOS they are channels of those packages.
     */
    fun listPushChannels(packageNames: Set<String>, userId: Int): Map<String, List<NotificationChannelDescriptor>>

    /** Whether Android lets an app have a badge. Asking about an app without channels can create an entry for it. */
    fun isBadgeAllowed(packageName: String, uid: Int): Boolean

    /** Lets an app have a badge. */
    fun allowBadge(packageName: String, uid: Int)

    /** Whether a user keeps the notifications of all apps off the lock screen. */
    fun hidesLockScreenNotifications(userId: Int): Boolean
}
