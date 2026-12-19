package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.AppOpSafetyClassifier
import io.github.suddenbook.permgrant.core.PermissionFlagConstants
import io.github.suddenbook.permgrant.core.ProtectedProcessGuard
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.AppOpSafetyTier
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageId
import io.github.suddenbook.permgrant.model.StageUserMetrics
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import java.util.TreeMap

/**
 * Stage 2: Audits or grants manifest-declared special AppOps, fixes stale ignored/errored normal
 * ops, and optionally grants safe undeclared or opt-in hazardous AppOps under the 3-tier safety policy.
 */
class AppOpsStage(
    private val packageGateway: PackageGateway,
    private val appOpsGateway: AppOpsGateway,
) : PermissionStage {
    override val stageId: StageId = StageId.APP_OPS

    /**
     * Executes AppOps auditing or enforcement across every targeted user profile.
     *
     * @param context Shared execution context containing dynamically discovered AppOps (shape: scalar StageExecutionContext, units: execution context).
     * @param onProgress Progress callback invoked per package (shape: function (Int, Int, Int) -> Unit, units: progress event).
     * @return Per-user AppOps metrics and per-op breakdown (shape: scalar StageExecutionResult, units: stage result).
     */
    override fun execute(
        context: StageExecutionContext,
        onProgress: (userId: Int, processed: Int, total: Int) -> Unit,
    ): StageExecutionResult {
        val startMs = context.nowMs()
        val dryRun = context.config.dryRun
        val includeUndeclared = context.config.stages.includeUndeclaredAppOps
        val includeHazardous = context.config.stages.includeHazardousAppOps

        val classified = context.appOpsCatalog.associateWith { descriptor ->
            AppOpSafetyClassifier.classify(descriptor, context.appOpsByCode)
        }

        val permToOps = HashMap<String, MutableList<AppOpDescriptor>>()
        for (descriptor in context.appOpsCatalog) {
            val tier = classified[descriptor] ?: continue
            if (tier == AppOpSafetyTier.HARD_BLOCKED) continue
            if (AppOpSafetyClassifier.isOwnedByDedicatedStage(descriptor.opName)) continue
            val perm = descriptor.permission ?: continue
            permToOps.getOrPut(perm) { ArrayList() }.add(descriptor)
        }

        val undeclaredTargetOps = buildUndeclaredCandidateOps(
            catalog = context.appOpsCatalog,
            classified = classified,
            includeUndeclared = includeUndeclared,
            includeHazardous = includeHazardous,
        )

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

            if (packages.isEmpty()) {
                onProgress(userId, 1, 1)
            }

            packages.forEachIndexed { index, app ->
                if (context.isCancelled()) return@forEachIndexed
                val dedicatedUid = context.isDedicatedUid(app.uid, packageGateway)
                val evaluatedSwitchOps = HashSet<Int>()

                // Category A & B: Manifest-declared permission-backed AppOps
                for (perm in app.requestedPermissions) {
                    val ops = permToOps[perm] ?: continue
                    for (descriptor in ops) {
                        val tier = classified[descriptor] ?: continue
                        if (tier == AppOpSafetyTier.HAZARDOUS_OPT_IN && !includeHazardous) continue
                        if (!evaluatedSwitchOps.add(descriptor.switchOp)) continue

                        if (tier == AppOpSafetyTier.NORMAL_DEFAULT_ALLOW) {
                            val switchPermission = context.appOpsByCode[descriptor.switchOp]?.permission
                            val resetResult = fixStaleNormalOp(
                                opCode = descriptor.opCode,
                                perm = perm,
                                switchPerm = switchPermission,
                                uid = app.uid,
                                packageName = app.packageName,
                                userId = userId,
                                dryRun = dryRun,
                            )
                            when (resetResult) {
                                NormalOpResult.CLEAN -> alreadyClean++
                                NormalOpResult.FIXED_OR_PENDING -> {
                                    actionable++
                                    breakdown[descriptor.opName] = (breakdown[descriptor.opName] ?: 0) + 1
                                }
                                NormalOpResult.SKIPPED -> Unit
                            }
                        } else {
                            val outcome = AppOpModeEnforcer.ensureAllowed(
                                appOpsGateway = appOpsGateway,
                                opCode = descriptor.opCode,
                                uid = app.uid,
                                packageName = app.packageName,
                                dedicatedUid = dedicatedUid,
                                dryRun = dryRun,
                            )
                            recordEnforcementOutcome(
                                outcome = outcome,
                                packageName = app.packageName,
                                opName = descriptor.opName,
                                onClean = { alreadyClean++ },
                                onActionable = { uidFixed ->
                                    actionable++
                                    if (uidFixed) uidConflictsFixed++
                                    breakdown[descriptor.opName] = (breakdown[descriptor.opName] ?: 0) + 1
                                },
                                onFailure = { err ->
                                    failed++
                                    if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                        errors.add(err)
                                    }
                                },
                            )
                        }
                    }
                }

                // Category C: Permission-less safe undeclared (+ optional hazardous) AppOps.
                // Never apply undeclared or hazardous ops to core OS UIDs (< 10000) or persistent processes.
                if (undeclaredTargetOps.isNotEmpty()) {
                    if (!ProtectedProcessGuard.canReceiveUndeclaredOrHazardousAppOps(app)) {
                        expectedSkipped++
                    } else {
                        for (descriptor in undeclaredTargetOps) {
                            if (!AppOpSafetyClassifier.isApplicableToPackage(descriptor, app)) continue
                            if (!evaluatedSwitchOps.add(descriptor.switchOp)) continue
                            val outcome = AppOpModeEnforcer.ensureAllowed(
                                appOpsGateway = appOpsGateway,
                                opCode = descriptor.opCode,
                                uid = app.uid,
                                packageName = app.packageName,
                                dedicatedUid = dedicatedUid,
                                dryRun = dryRun,
                            )
                            recordEnforcementOutcome(
                                outcome = outcome,
                                packageName = app.packageName,
                                opName = descriptor.opName,
                                onClean = { alreadyClean++ },
                                onActionable = { uidFixed ->
                                    actionable++
                                    if (uidFixed) uidConflictsFixed++
                                    breakdown[descriptor.opName] = (breakdown[descriptor.opName] ?: 0) + 1
                                },
                                onFailure = { err ->
                                    failed++
                                    if (errors.size < PermissionFlagConstants.MAX_ERROR_SAMPLES_PER_USER) {
                                        errors.add(err)
                                    }
                                },
                            )
                        }
                    }
                }

                onProgress(userId, index + 1, packages.size)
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

    /**
     * Pre-computes deduplicated candidate undeclared AppOps governed by the safety tier toggles.
     *
     * @param catalog Full discovered AppOps list (shape: [N] AppOpDescriptor, units: op catalog).
     * @param classified Safety tier mapping for each descriptor (shape: map of AppOpDescriptor -> AppOpSafetyTier, units: tier map).
     * @param includeUndeclared Whether safe undeclared ops are enabled (shape: scalar Boolean, units: flag).
     * @param includeHazardous Whether opt-in hazardous ops are enabled (shape: scalar Boolean, units: flag).
     * @return Deduplicated candidate ops ordered by opCode (shape: [K] AppOpDescriptor, units: target ops).
     */
    private fun buildUndeclaredCandidateOps(
        catalog: List<AppOpDescriptor>,
        classified: Map<AppOpDescriptor, AppOpSafetyTier>,
        includeUndeclared: Boolean,
        includeHazardous: Boolean,
    ): List<AppOpDescriptor> {
        if (!includeUndeclared && !includeHazardous) return emptyList()
        val seenSwitchOps = HashSet<Int>()
        val selected = ArrayList<AppOpDescriptor>()
        for (descriptor in catalog) {
            val tier = classified[descriptor] ?: continue
            val eligible = AppOpSafetyClassifier.isEligibleForUndeclaredGrant(
                descriptor = descriptor,
                tier = tier,
                includeUndeclared = includeUndeclared,
                includeHazardous = includeHazardous,
            )
            if (eligible && seenSwitchOps.add(descriptor.switchOp)) {
                selected.add(descriptor)
            }
        }
        return selected
    }

    private enum class NormalOpResult { CLEAN, FIXED_OR_PENDING, SKIPPED }

    /**
     * Resets a stale MODE_IGNORED or MODE_ERRORED override on a normal/runtime op when its permission is granted.
     *
     * @param opCode Numeric AppOpsManager operation code (shape: scalar Int, units: AppOp code).
     * @param perm Backing Android permission name (shape: scalar String, units: permission identifier).
     * @param switchPerm Backing permission of the canonical switchOp if different from [perm] (shape: nullable scalar String, units: permission identifier).
     * @param uid Effective multi-user Linux UID (shape: scalar Int, units: Android UID).
     * @param packageName Target package name (shape: scalar String, units: package name).
     * @param userId Target Android user profile ID (shape: scalar Int, units: Android user ID).
     * @param dryRun True to audit without mutating state (shape: scalar Boolean, units: flag).
     * @return Resolution category for the normal op (shape: scalar NormalOpResult, units: outcome enum).
     */
    private fun fixStaleNormalOp(
        opCode: Int,
        perm: String,
        switchPerm: String?,
        uid: Int,
        packageName: String,
        userId: Int,
        dryRun: Boolean,
    ): NormalOpResult {
        val currentMode = runCatching { appOpsGateway.checkOperationRaw(opCode, uid, packageName) }
            .getOrNull() ?: return NormalOpResult.SKIPPED
        if (currentMode != PermissionFlagConstants.MODE_IGNORED &&
            currentMode != PermissionFlagConstants.MODE_ERRORED
        ) {
            return NormalOpResult.CLEAN
        }
        val permGranted = runCatching {
            packageGateway.checkPermission(perm, packageName, userId) ==
                PermissionFlagConstants.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!permGranted) return NormalOpResult.SKIPPED
        // For switch-aliased ops (e.g. WIFI_SCAN -> COARSE_LOCATION), require the switchOp's governing permission too.
        if (!switchPerm.isNullOrBlank() && switchPerm != perm) {
            val switchGranted = runCatching {
                packageGateway.checkPermission(switchPerm, packageName, userId) ==
                    PermissionFlagConstants.PERMISSION_GRANTED
            }.getOrDefault(false)
            if (!switchGranted) return NormalOpResult.SKIPPED
        }
        if (dryRun) return NormalOpResult.FIXED_OR_PENDING

        return runCatching {
            appOpsGateway.setMode(opCode, uid, packageName, PermissionFlagConstants.MODE_DEFAULT)
            var after = appOpsGateway.checkOperationRaw(opCode, uid, packageName)
            if (after == PermissionFlagConstants.MODE_IGNORED || after == PermissionFlagConstants.MODE_ERRORED) {
                appOpsGateway.setMode(opCode, uid, packageName, PermissionFlagConstants.MODE_ALLOWED)
                after = appOpsGateway.checkOperationRaw(opCode, uid, packageName)
            }
            if (after == PermissionFlagConstants.MODE_ALLOWED || after == PermissionFlagConstants.MODE_FOREGROUND) {
                NormalOpResult.FIXED_OR_PENDING
            } else {
                NormalOpResult.SKIPPED
            }
        }.getOrDefault(NormalOpResult.SKIPPED)
    }

    private inline fun recordEnforcementOutcome(
        outcome: AppOpModeEnforcer.Outcome,
        packageName: String,
        opName: String,
        onClean: () -> Unit,
        onActionable: (uidFixed: Boolean) -> Unit,
        onFailure: (String) -> Unit,
    ) {
        when (outcome.status) {
            AppOpModeEnforcer.Status.ALREADY_ALLOWED -> onClean()
            AppOpModeEnforcer.Status.WOULD_GRANT -> onActionable(false)
            AppOpModeEnforcer.Status.GRANTED -> onActionable(outcome.uidConflictFixed)
            AppOpModeEnforcer.Status.FAILED -> onFailure("$packageName | $opName -> ${outcome.errorMessage}")
        }
    }
}
