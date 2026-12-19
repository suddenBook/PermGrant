package io.github.suddenbook.permgrant.ui.state

import io.github.suddenbook.permgrant.model.RootEnvironmentInfo

/**
 * Represents the UI-visible lifecycle state of the privileged RootService session.
 */
sealed interface RootConnectionState {
    /** Initial or retry probe in progress. */
    data object Checking : RootConnectionState

    /** Connected to uid=0 RootService with verified environment metadata. */
    data class Connected(val info: RootEnvironmentInfo) : RootConnectionState

    /** Superuser access denied, unavailable, or RootService failed to bind. */
    data class Unavailable(val reason: String) : RootConnectionState
}
