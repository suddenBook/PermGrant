package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over IDeviceIdleController for permanent Doze / battery optimization allowlisting.
 */
interface DeviceIdleGateway {
    /** Returns all package names currently on the permanent DeviceIdle power-save whitelist. */
    fun getFullPowerWhitelist(): Set<String>

    /** Adds a single package to the permanent DeviceIdle power-save whitelist. */
    fun addPowerSaveWhitelistApp(packageName: String)

    /** Adds a batch of packages to the permanent DeviceIdle power-save whitelist. */
    fun addPowerSaveWhitelistApps(packageNames: List<String>)
}
