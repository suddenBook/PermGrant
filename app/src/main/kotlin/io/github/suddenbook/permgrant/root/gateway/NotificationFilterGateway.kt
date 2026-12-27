package io.github.suddenbook.permgrant.root.gateway

import io.github.suddenbook.permgrant.core.NotificationDisplaySwitch

/**
 * Abstraction over the filter HyperOS's SystemUI puts between a notification and the screen.
 *
 * Every user has a SystemUI with a store of its own, in which an app is known by its package name alone. The one that
 * shows a notification decides about it, and it shows those of its own user and of the profiles of that user. One
 * entry therefore serves every copy of an app.
 */
interface NotificationFilterGateway {
    /**
     * Lists the switches the SystemUI of a user offers, which differ from version to version. There are none when the
     * user has no SystemUI of HyperOS and also when it could not be started.
     */
    fun switchesOf(userId: Int): Set<NotificationDisplaySwitch>

    /**
     * Reads a switch of an app or, with a [channelId], of one of its channels. For a channel the answer is yes only if
     * the switch is on for the app as well.
     *
     * One question can do harm. Asked about [NotificationDisplaySwitch.PERMANENT] while it has nothing stored, SystemUI
     * stores "off" for good if the app is not installed for this very user or may not post such notifications.
     */
    fun isOn(switch: NotificationDisplaySwitch, packageName: String, channelId: String?, userId: Int): Boolean

    /** Asks SystemUI to switch something on. It does not say whether it complied. */
    fun switchOn(switch: NotificationDisplaySwitch, packageName: String, channelId: String?, userId: Int)

    /** Lets go of the SystemUI of a user. That of a profile runs only for as long as somebody asks it something. */
    fun release(userId: Int)
}
