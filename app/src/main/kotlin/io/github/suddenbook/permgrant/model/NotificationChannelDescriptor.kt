package io.github.suddenbook.permgrant.model

/** What a notification channel asks for, which decides the display switches of HyperOS that matter to it. */
data class NotificationChannelDescriptor(
    val id: String,
    /** Importance on Android's scale. A channel in a blocked group counts as blocked itself. */
    val importance: Int,
    val hasSound: Boolean = false,
    val vibrates: Boolean = false,
    val showsLight: Boolean = false,
    /** True when somebody took the pop-ups or the place on the lock screen away in the settings of the channel. */
    val isLoweredByHand: Boolean = false,
)
