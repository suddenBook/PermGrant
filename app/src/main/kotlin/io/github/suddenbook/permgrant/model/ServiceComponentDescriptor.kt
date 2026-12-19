package io.github.suddenbook.permgrant.model

import kotlinx.serialization.Serializable

/**
 * Identifies an Android service component without requiring framework ComponentName in pure JVM tests.
 *
 * @property packageName Owning Android package name (shape: scalar String, units: package name).
 * @property className Fully qualified component class name (shape: scalar String, units: class name).
 */
@Serializable
data class ServiceComponentDescriptor(
    val packageName: String,
    val className: String,
) {
    /**
     * Renders the component in canonical Android flattened format ("package/class").
     *
     * @return Flattened component identifier string (shape: scalar String, units: ComponentName string).
     */
    fun flatten(): String = "$packageName/$className"
}
