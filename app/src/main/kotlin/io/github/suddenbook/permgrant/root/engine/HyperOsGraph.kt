package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsRuntimePermissions
import io.github.suddenbook.permgrant.core.HyperOsSwitch
import io.github.suddenbook.permgrant.root.binder.LbeGrantRecordGateway
import io.github.suddenbook.permgrant.root.binder.MediaProviderAccessGateway
import io.github.suddenbook.permgrant.root.binder.ReflectedHyperOsPlatformGateway
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway

/** Wires what only a device with HyperOS or MIUI has: the gateways to Xiaomi's own apps and the stages that use them. */
internal class HyperOsGraph(
    isInternational: Boolean,
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val appOpsGateway: AppOpsGateway,
) : AutoCloseable {
    private val platformGateway = ReflectedHyperOsPlatformGateway(isInternational)
    private val mediaAccessGateway = MediaProviderAccessGateway()
    private val grantRecordGateway = LbeGrantRecordGateway(packageGateway, permissionGateway, platformGateway)

    /** Runtime permissions that need an op opened along with them; builds for China define them, others do not. */
    val enforcingOps: Map<String, HyperOsSwitch> = HyperOsRuntimePermissions.ENFORCING_OPS
        .filterValues { switch -> !isInternational && appOpsGateway.isVendorOp(switch.opCode) }

    /** Builds the stages only HyperOS has. */
    fun createStages(): List<PermissionStage> = listOf(
        HyperOsPermissionStage(packageGateway, permissionGateway, appOpsGateway, mediaAccessGateway, enforcingOps),
        HyperOsAutostartStage(appOpsGateway, platformGateway),
        HyperOsGrantRecordStage(
            packageGateway = packageGateway,
            permissionGateway = permissionGateway,
            appOpsGateway = appOpsGateway,
            recordGateway = grantRecordGateway,
            platformGateway = platformGateway,
        ),
    )

    /** Lets go of the apps behind the gateways, which stay in memory for as long as the root process holds on to them. */
    override fun close() {
        mediaAccessGateway.close()
        grantRecordGateway.close()
    }
}
