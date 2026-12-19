package io.github.suddenbook.permgrant.core

import kotlinx.serialization.json.Json

/**
 * Provides the single shared Kotlinx Serialization JSON configuration used across IPC and storage.
 */
object PermGrantJson {
    /**
     * Shared JSON codec ignoring unknown keys for forward-compatible serialization.
     */
    val codec: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}
