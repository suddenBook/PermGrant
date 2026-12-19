package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/** Identifies an Android service component without requiring framework ComponentName in pure JVM tests. */
@Serializable
data class ServiceComponentDescriptor(
    val packageName: String,
    val className: String,
) {
    /** Renders the component in canonical Android flattened format ("package/class"). */
    fun flatten(): String = "$packageName/$className"
}
