package io.github.suddenbook.permgrant.ui.state

/**
 * A one-off message for the snackbar.
 *
 * The id lets the screen acknowledge exactly the message it has shown, so a newer one that arrived in the
 * meantime is not discarded along with it.
 */
data class UserMessage(
    val id: Long,
    val text: String,
)
