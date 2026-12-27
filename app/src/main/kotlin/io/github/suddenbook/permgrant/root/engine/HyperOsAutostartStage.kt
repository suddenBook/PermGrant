package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.HyperOsSwitches
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.HyperOsPlatformGateway

/**
 * HyperOS only: Audits or allows autostart. While it is off, an app that is not running gets no boot, push or other
 * broadcasts, its jobs and syncs are dropped, and its notification listener is not connected.
 */
class HyperOsAutostartStage(
    private val appOpsGateway: AppOpsGateway,
    private val platformGateway: HyperOsPlatformGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.HYPEROS_AUTOSTART

    /**
     * Audits or allows autostart per package. That is one item however many ops stand behind it, reported under the op
     * whose outcome says most about the package.
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val switches = buildList {
            add(HyperOsSwitches.AUTO_START)
            add(HyperOsSwitches.AUTO_START_DISPLAY)
            if (platformGateway.isInternational) add(HyperOsSwitches.BOOT_COMPLETED)
        }.filter { switch -> appOpsGateway.isVendorOp(switch.opCode) }

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            pass.forEachPackage { app ->
                if (!UidClassifier.isAppUid(app.uid)) {
                    metrics.skipped()
                    return@forEachPackage
                }
                // Most preinstalled apps have no switch on screen, so for them only what takes effect counts.
                val hasSwitchOnScreen = !app.isSystemApp || platformGateway.restrictsAutostart(app.packageName)
                val decisive = switches
                    .filter { switch -> hasSwitchOnScreen || switch != HyperOsSwitches.AUTO_START_DISPLAY }
                    .map { switch -> switch to context.appOps.ensureAllowed(switch.opCode, app) }
                    .maxByOrNull { (_, outcome) -> SEVERITY.indexOf(outcome.status) }
                if (decisive == null) {
                    metrics.skipped(HyperOsPermissionStage.OPS_UNKNOWN_KEY)
                } else {
                    val (switch, outcome) = decisive
                    metrics.record(outcome, app.packageName, switch.name)
                }
            }
        }
    }

    private companion object {
        /** Orders outcomes by how much they say about the package as a whole, the most telling one last. */
        val SEVERITY: List<AppOpModeEnforcer.Status> = listOf(
            AppOpModeEnforcer.Status.ALREADY_ALLOWED,
            AppOpModeEnforcer.Status.WOULD_GRANT,
            AppOpModeEnforcer.Status.GRANTED,
            AppOpModeEnforcer.Status.FOLLOWS_PERMISSION,
            AppOpModeEnforcer.Status.FAILED,
        )
    }
}
