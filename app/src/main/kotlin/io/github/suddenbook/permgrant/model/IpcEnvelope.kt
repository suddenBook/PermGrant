package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * One answer the root service writes to a pipe: the payload, or the reason it could not be produced.
 *
 * The envelope only decodes once its last byte has arrived, so a reader that reaches the end of the pipe without
 * one knows that the writer went away in the middle of answering.
 */
@Serializable
data class IpcEnvelope<T>(
    val payload: T? = null,
    val error: String? = null,
)
