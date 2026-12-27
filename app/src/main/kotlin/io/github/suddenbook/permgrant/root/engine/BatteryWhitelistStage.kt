package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.root.gateway.DeviceIdleGateway

/**
 * Stage 8 (opt-in): Adds scoped packages to the permanent DeviceIdle Doze whitelist and enforces
 * SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS AppOp where available.
 *
 * The whitelist is one list for the whole device, so a package is settled once, in the first user that has it.
 */
class BatteryWhitelistStage(
    private val deviceIdleGateway: DeviceIdleGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.BATTERY_WHITELIST

    /** Audits or adds scoped packages to the permanent DeviceIdle power-save allowlist. */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val dryRun = context.config.dryRun
        val powerExemptOp = context.findOpCodeByName(POWER_EXEMPT_KEY)
        val settledPackages = HashSet<String>()
        var whitelistRead = false
        var whitelist: Set<String>? = null

        return context.runStage(stageId, onProgress) { pass ->
            val metrics = pass.metrics
            // Read once per run. When the read fails, the whitelist part is skipped and the op part still runs.
            if (!whitelistRead) {
                whitelistRead = true
                whitelist = metrics.read("deviceidle whitelist") { deviceIdleGateway.getFullPowerWhitelist() }
            }
            val listed = whitelist
            val pending = ArrayList<String>()

            pass.forEachPackage { app ->
                if (!UidClassifier.isAppUid(app.uid)) {
                    metrics.skipped()
                    return@forEachPackage
                }
                if (listed != null && settledPackages.add(app.packageName)) {
                    when {
                        app.packageName in listed -> metrics.clean()
                        // The whitelist exempts the whole app id, which would reach an excluded package sharing it.
                        context.sharesAppIdWithOutOfScopePackage(app.uid) ->
                            metrics.skipped(BackgroundDataStage.SHARED_UID_OUT_OF_SCOPE_KEY)
                        dryRun -> metrics.actionable(WHITELIST_KEY)
                        else -> pending.add(app.packageName)
                    }
                }
                if (powerExemptOp != null) {
                    metrics.record(context.appOps.ensureAllowed(powerExemptOp, app), app.packageName, POWER_EXEMPT_KEY)
                }
            }

            if (pending.isNotEmpty() && !context.shouldStop()) {
                submitAndVerify(pending, metrics)
            }
        }
    }

    /**
     * Submits the packages in chunks, then reads the whitelist back once. The platform skips names it does not
     * know without an error, so only a package that shows up on the list counts as added.
     */
    private fun submitAndVerify(pending: List<String>, metrics: StageMetricsBuilder) {
        val problems = ArrayList<String>()
        var accepted = 0
        for (chunk in pending.chunked(WHITELIST_CHUNK_SIZE)) {
            gatewayCall { deviceIdleGateway.addPowerSaveWhitelistApps(chunk) }
                .onSuccess { count -> accepted += count }
                .onFailure { error -> problems.add(describeError(error)) }
        }
        val listedNow = gatewayCall { deviceIdleGateway.getFullPowerWhitelist() }
            .onFailure { error -> problems.add("read-back failed: ${describeError(error)}") }
            .getOrNull()

        val detail = "the platform accepted $accepted of ${pending.size} names" +
            if (problems.isEmpty()) "" else "; ${problems.joinToString("; ")}"
        for (packageName in pending) {
            if (listedNow != null && packageName in listedNow) {
                metrics.actionable(WHITELIST_KEY)
            } else {
                metrics.fail("$packageName (deviceidle) -> not on the whitelist after the add ($detail)")
            }
        }
    }

    companion object {
        /** Breakdown key for packages that were or would be added to the power-save whitelist. */
        const val WHITELIST_KEY: String = "DEVICEIDLE_WHITELIST"

        /** Breakdown key and op name of the power restriction exemption. */
        const val POWER_EXEMPT_KEY: String = "SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"

        /** Keeps one Binder transaction small however many packages are pending. */
        private const val WHITELIST_CHUNK_SIZE: Int = 100
    }
}
