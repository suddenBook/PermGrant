package io.github.suddenbook.permgrant.root.gateway

/**
 * Abstraction over IDeviceIdleController for permanent Doze / battery optimization allowlisting.
 */
interface DeviceIdleGateway {
    /**
     * Returns all package names currently on the permanent DeviceIdle power-save whitelist.
     *
     * @return Set of whitelisted package names (shape: set of [N] Strings, units: package names).
     */
    fun getFullPowerWhitelist(): Set<String>

    /**
     * Adds a single package to the permanent DeviceIdle power-save whitelist.
     *
     * @param packageName Target package name (shape: scalar String, units: package name).
     */
    fun addPowerSaveWhitelistApp(packageName: String)

    /**
     * Adds a batch of packages to the permanent DeviceIdle power-save whitelist.
     *
     * @param packageNames Target package names to allowlist (shape: [N] Strings, units: package names).
     */
    fun addPowerSaveWhitelistApps(packageNames: List<String>)
}
