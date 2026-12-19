package io.github.suddenbook.permgrant.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import io.github.suddenbook.permgrant.core.PermGrantJson
import io.github.suddenbook.permgrant.model.PersistedAppSettings
import java.io.InputStream
import java.io.OutputStream

/**
 * Stores the settings as one JSON document.
 *
 * Bytes that do not decode are reported as corruption, which lets DataStore replace the file instead of failing
 * every read.
 */
object PersistedAppSettingsSerializer : Serializer<PersistedAppSettings> {
    override val defaultValue: PersistedAppSettings = PersistedAppSettings()

    override suspend fun readFrom(input: InputStream): PersistedAppSettings =
        try {
            PermGrantJson.codec.decodeFromString<PersistedAppSettings>(input.readBytes().decodeToString())
        } catch (error: IllegalArgumentException) {
            // Malformed JSON and values that do not fit the type both surface as this exception family.
            throw CorruptionException("Stored settings cannot be decoded", error)
        }

    override suspend fun writeTo(t: PersistedAppSettings, output: OutputStream) {
        output.write(PermGrantJson.codec.encodeToString(t).encodeToByteArray())
    }
}
