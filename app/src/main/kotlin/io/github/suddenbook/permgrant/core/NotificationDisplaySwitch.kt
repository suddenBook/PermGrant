package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.NotificationChannelDescriptor

/**
 * The switches by which HyperOS decides how the notifications of an app may show themselves.
 *
 * Each of them only holds back what a channel asks for. A channel that asks for no sound makes none whatever its switch
 * says, so there is nothing to gain from a switch that has nothing to hold back.
 */
enum class NotificationDisplaySwitch(
    /** True when each channel has the switch as well. It is on for a channel only while it is on for the app too. */
    val isPerChannel: Boolean = false,
    /** True for sound, vibration and light, which a run can leave as they are. */
    val isSignal: Boolean = false,
    /** Last SDK on which the switch has an effect. */
    val lastSdk: Int = Int.MAX_VALUE,
    /** First SDK on which a profile has the switch to itself. Before that it follows the user it belongs to. */
    val firstSdkPerProfile: Int = Int.MAX_VALUE,
) {
    POP_UP(isPerChannel = true),
    LOCK_SCREEN(isPerChannel = true),

    /** The number on the icon of an app. */
    BADGE,

    /** The raised place for something under way, such as a delivery or a timer. */
    SPOTLIGHT(firstSdkPerProfile = 0),

    /** Notifications that stay for as long as something runs. While this is off they are not shown at all. */
    PERMANENT(firstSdkPerProfile = 37),
    SOUND(isPerChannel = true, isSignal = true),
    VIBRATION(isPerChannel = true, isSignal = true),

    /** From Android 16 on only the channel itself decides. */
    LIGHT(isPerChannel = true, isSignal = true, lastSdk = 35),
    ;

    /** Tells whether the switch can hold back anything a channel asks for. */
    fun concerns(channel: NotificationChannelDescriptor): Boolean = when {
        !isPerChannel -> false
        // The one channel of an app from before there were channels. Each of its notifications asks for itself.
        channel.importance == IMPORTANCE_UNSPECIFIED -> true
        this == POP_UP -> channel.importance >= IMPORTANCE_HIGH
        this == LOCK_SCREEN -> channel.importance >= IMPORTANCE_LOW
        channel.importance < IMPORTANCE_DEFAULT -> false
        this == SOUND -> channel.hasSound
        // While the phone is set to vibrate, a channel with a sound vibrates in its place.
        this == VIBRATION -> channel.vibrates || channel.hasSound
        else -> channel.showsLight
    }

    private companion object {
        /** Android's levels of importance. Below the low one a notification appears only at the end of the list. */
        const val IMPORTANCE_UNSPECIFIED = -1000
        const val IMPORTANCE_LOW = 2
        const val IMPORTANCE_DEFAULT = 3
        const val IMPORTANCE_HIGH = 4
    }
}
