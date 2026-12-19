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
    )

    /** Reads all package names currently on the permanent DeviceIdle power-save whitelist. */
    override fun getFullPowerWhitelist(): Set<String> {
        @Suppress("UNCHECKED_CAST")
        val packages = ReflectionMethodResolver.invokeUnwrapped(
            getFullPowerWhitelistMethod,
            deviceIdleService,
        ) as? Array<String>
        return packages?.toSet().orEmpty()
    }

    /** Adds one package to the permanent DeviceIdle power-save whitelist. */
    override fun addPowerSaveWhitelistApp(packageName: String) {
        ReflectionMethodResolver.invokeUnwrapped(addSingleMethod, deviceIdleService, packageName)
    }

    /** Adds multiple packages in safe Binder-sized chunks, falling back to single-package calls. */
    override fun addPowerSaveWhitelistApps(packageNames: List<String>) {
        if (packageNames.isEmpty()) return
        if (addBatchMethod != null) {
            packageNames.chunked(BATCH_CHUNK_SIZE).forEach { chunk ->
                ReflectionMethodResolver.invokeUnwrapped(addBatchMethod, deviceIdleService, chunk)
            }
        } else {
            packageNames.forEach { pkg -> addPowerSaveWhitelistApp(pkg) }
        }
    }

    companion object {
        private const val BATCH_CHUNK_SIZE: Int = 100
    }
}
