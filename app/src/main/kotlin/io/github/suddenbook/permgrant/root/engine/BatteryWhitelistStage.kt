package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.UidClassifier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.DeviceIdleGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import java.util.TreeMap

/**
 * Stage 8 (opt-in): Adds scoped packages to the permanent DeviceIdle Doze whitelist and enforces
 * SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS AppOp where available.
 */
class BatteryWhitelistStage(
    private val packageGateway: PackageGateway,
    private val deviceIdleGateway: DeviceIdleGateway,
    private val appOpsGateway: AppOpsGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.BATTERY_WHITELIST

    /**
     * Audits or adds scoped packages to the permanent DeviceIdle power-save allowlist.
     *
     * @param context Shared execution context with scoped packages and AppOps lookup (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user battery-whitelist metrics (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val powerExemptOp = context.findOpCodeByName("SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS")
        val initialWhitelist = runCatching { deviceIdleGateway.getFullPowerWhitelist() }
            .getOrDefault(emptySet())
        val confirmedWhitelist = HashSet<String>(initialWhitelist)
        val dryRunAccountedGlobal = HashSet<String>(initialWhitelist)
        val userResults = ArrayList<StageUserMetrics>(context.userIds.size)

        for (userId in context.userIds) {
            if (context.isCancelled()) break
            val packages = context.packagesByUser[userId].orEmpty()
            var actionable = 0
            var alreadyClean = 0
            var uidConflictsFixed = 0
            var expectedSkipped = 0
            var failed = 0
            val breakdown = TreeMap<String, Int>()
            val errors = ArrayList<String>()
            val pendingWhitelistBatch = LinkedHashSet<String>()

            if (packages.isEmpty()) {
                onProgress(userId, 1, 1)
            }

            packages.forEachIndexed { index, app ->
                if (context.isCancelled()) return@forEachIndexed
                if (!UidClassifier.isAppUid(app.uid)) {
                    expectedSkipped++
                    onProgress(userId, index + 1, packages.size)
                    return@forEachIndexed
                }

                if (app.packageName in confirmedWhitelist) {
                    alreadyClean++
                } else if (dryRun) {
                    if (dryRunAccountedGlobal.add(app.packageName)) {
                        actionable++
                        breakdown["DEVICEIDLE_WHITELIST"] = (breakdown["DEVICEIDLE_WHITELIST"] ?: 0) + 1
                    } else {
                        alreadyClean++
                    }
                } else {
                    pendingWhitelistBatch.add(app.packageName)
                }

                if (powerExemptOp != null) {
                    val outcome = AppOpModeEnforcer.ensureAllowed(
                        appOpsGateway = appOpsGateway,
                        opCode = powerExemptOp,
                        uid = app.uid,
                        packageName = app.packageName,
                        dedicatedUid = context.isDedicatedUid(app.uid, packageGateway),
                        dryRun = dryRun,
                    )
                    when (outcome.status) {
                        AppOpModeEnforcer.Status.ALREADY_ALLOWED -> alreadyClean++
                        AppOpModeEnforcer.Status.WOULD_GRANT -> {
                            actionable++
                            breakdown["SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"] =
                                (breakdown["SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.GRANTED -> {
                            actionable++
                            if (outcome.uidConflictFixed) uidConflictsFixed++
                            breakdown["SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"] =
                                (breakdown["SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS"] ?: 0) + 1
                        }
                        AppOpModeEnforcer.Status.FAILED -> {
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("${app.packageName} | POWER_EXEMPT -> ${outcome.errorMessage}")
                            }
                        }
                    }
                }

                onProgress(userId, index + 1, packages.size)
            }

            if (!dryRun && pendingWhitelistBatch.isNotEmpty() && !context.isCancelled()) {
                val batchList = pendingWhitelistBatch.toList()
                runCatching {
                    deviceIdleGateway.addPowerSaveWhitelistApps(batchList)
                    confirmedWhitelist.addAll(batchList)
                    actionable += batchList.size
                    breakdown["DEVICEIDLE_WHITELIST"] =
                        (breakdown["DEVICEIDLE_WHITELIST"] ?: 0) + batchList.size
                }.onFailure { batchErr ->
                    // Fall back to individual additions so one invalid package never fails the entire batch.
                    for (pkg in batchList) {
                        if (context.isCancelled()) break
                        runCatching {
                            deviceIdleGateway.addPowerSaveWhitelistApp(pkg)
                            confirmedWhitelist.add(pkg)
                            actionable++
                            breakdown["DEVICEIDLE_WHITELIST"] = (breakdown["DEVICEIDLE_WHITELIST"] ?: 0) + 1
                        }.onFailure { singleErr ->
                            failed++
                            if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                errors.add("$pkg (deviceidle) -> ${singleErr.javaClass.simpleName}: ${singleErr.message ?: batchErr.message}")
                            }
                        }
                    }
                }
            }

            userResults.add(
                StageUserMetrics(
                    userId = userId,
                    packagesEvaluated = packages.size,
                    actionableCount = actionable,
                    alreadyCleanCount = alreadyClean,
                    uidConflictsFixedCount = uidConflictsFixed,
                    expectedSkippedCount = expectedSkipped,
                    failedCount = failed,
                    breakdownByKey = breakdown,
                    errorSamples = errors,
                ),
            )
        }

        return StageExecutionResult(
            stageId = stageId,
            dryRun = dryRun,
            elapsedMs = (context.nowMs() - startMs).coerceAtLeast(0L),
            perUserMetrics = userResults,
        )
    }
}
