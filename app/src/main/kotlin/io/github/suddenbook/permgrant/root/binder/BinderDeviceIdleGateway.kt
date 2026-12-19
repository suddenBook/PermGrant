package io.github.suddenbook.permgrant.root.binder

import io.github.suddenbook.permgrant.root.binder.common.BinderServiceLookup
import io.github.suddenbook.permgrant.root.binder.common.ReflectionMethodResolver
import io.github.suddenbook.permgrant.root.gateway.DeviceIdleGateway

/**
 * Adaptive Binder adapter over IDeviceIdleController ("deviceidle") for Doze power-save allowlisting.
 */
class BinderDeviceIdleGateway(
    private val deviceIdleService: Any = BinderServiceLookup.requireService(
        serviceName = "deviceidle",
        interfaceClassName = "android.os.IDeviceIdleController",
    ),
) : DeviceIdleGateway {
    private val getFullPowerWhitelistMethod = ReflectionMethodResolver.findMethodOrNull(
        deviceIdleService.javaClass,
        "getFullPowerWhitelist",
    ) ?: error("IDeviceIdleController.getFullPowerWhitelist() not found")

    private val addSingleMethod = ReflectionMethodResolver.findMethodOrNull(
        deviceIdleService.javaClass,
        "addPowerSaveWhitelistApp",
        String::class.java,
    ) ?: error("IDeviceIdleController.addPowerSaveWhitelistApp(String) not found")

    private val addBatchMethod = ReflectionMethodResolver.findMethodOrNull(
        deviceIdleService.javaClass,
        "addPowerSaveWhitelistApps",
        List::class.java,
    ) ?: error("IDeviceIdleController.addPowerSaveWhitelistApps(List) not found")

    /** Reads all package names currently on the permanent DeviceIdle power-save whitelist. */
    override fun getFullPowerWhitelist(): Set<String> {
        val packages = ReflectionMethodResolver.invokeUnwrapped(
            getFullPowerWhitelistMethod,
            deviceIdleService,
        ) as Array<*>? ?: error("IDeviceIdleController.getFullPowerWhitelist() returned no list")
        return packages.filterIsInstance<String>().toSet()
    }

    /** Adds one package to the permanent DeviceIdle power-save whitelist. */
    override fun addPowerSaveWhitelistApp(packageName: String) {
        ReflectionMethodResolver.invokeUnwrapped(addSingleMethod, deviceIdleService, packageName)
    }

    /** Adds the packages in one Binder call and returns the platform's count of accepted names. */
    override fun addPowerSaveWhitelistApps(packageNames: List<String>): Int {
        if (packageNames.isEmpty()) return 0
        return ReflectionMethodResolver.invokeUnwrapped(addBatchMethod, deviceIdleService, packageNames) as Int
    }
}
