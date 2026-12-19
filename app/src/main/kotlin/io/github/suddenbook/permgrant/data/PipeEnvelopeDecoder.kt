package io.github.suddenbook.permgrant.data

import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.model.IpcEnvelope

/**
 * Decodes what a pipe delivered before it ended. Null means the text is not a complete envelope, which is how a
 * reader notices that the root process went away in the middle of writing.
 */
internal inline fun <reified T> decodePipeEnvelope(text: String): IpcEnvelope<T>? =
    try {
        PermGrantJson.codec.decodeFromString<IpcEnvelope<T>>(text)
    } catch (error: IllegalArgumentException) {
        null
    }
