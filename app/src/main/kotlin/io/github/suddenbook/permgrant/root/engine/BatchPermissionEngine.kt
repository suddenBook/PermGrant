package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.filterPackagesByScope
import io.github.suddenbook.permgrant.core.resolvePermissionDerivedOps
import io.github.suddenbook.permgrant.model.AppOpDescriptor
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.AppOpsPersistenceGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.PermissionGateway
import io.github.suddenbook.permgrant.root.gateway.UserGateway

/**
 * Orchestrates all enabled permission stages across active Android user profiles with live progress,
 * cooperative cancellation, and automatic AppOps disk flushing after mutating runs. A run ends early, without
 * persistence, when SystemServer dies under it.
 */
class BatchPermissionEngine(
    private val userGateway: UserGateway,
    private val packageGateway: PackageGateway,
    private val permissionGateway: PermissionGateway,
    private val appOpsGateway: AppOpsGateway,
    private val appOpsPersistenceGateway: AppOpsPersistenceGateway,
    private val stages: List<PermissionStage>,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val selfPackageName: String? = null,
) {
    /** Runs either a read-only audit or a full mutating permission grant pass for enabled stages. */
    fun execute(
        config: RunConfiguration,
        isCancelled: () -> Boolean = { false },
        onProgress: (StageProgressUpdate) -> Unit = {},
    ): BatchRunReport {
        val runStartMs = nowMs()
        val warnings = ArrayList<String>()
        val stageResults = ArrayList<StageExecutionResult>()
        val cancellation = RunCancellation(isCancelled)
        var targetUserIds = listOf(SYSTEM_USER_ID)
        var modeReader: AppOpModeReader? = null
        var stagesStarted = 0
        var aborted = false

        try {
            targetUserIds = resolveTargetUsers(config, warnings)
            val context = prepareContext(config, targetUserIds, cancellation, warnings)
            modeReader = context.opModes
            val enabledStages = stages.filter { stage -> config.stages.isStageEnabled(stage.stageId) }
            for ((stageIndex, stage) in enabledStages.withIndex()) {
                if (cancellation.shouldStop()) break
                stagesStarted++
                try {
                    stageResults.add(executeStage(stage, stageIndex, enabledStages.size, context, onProgress))
                } catch (abort: RunAbortedException) {
                    throw abort
                } catch (error: Exception) {
                    warnings.add("Stage '${stage.stageId.displayName}' stopped unexpectedly: ${describeError(error)}")
                }
            }
        } catch (abort: RunAbortedException) {
            aborted = true
            warnings.add("Run aborted, remaining work skipped: ${abort.message}")
        }
        modeReader?.mismatchWarning?.let(warnings::add)

        val flushed = !config.dryRun && !aborted && stagesStarted > 0 && flushAppOps(warnings)

        val finishedAtMs = nowMs()
        return BatchRunReport(
            timestampEpochMs = finishedAtMs,
            dryRun = config.dryRun,
            cancelled = cancellation.stoppedWork,
            totalElapsedMs = (finishedAtMs - runStartMs).coerceAtLeast(0L),
            userIds = targetUserIds,
            stageResults = stageResults,
            appOpsFlushed = flushed,
            warnings = warnings,
            aborted = aborted,
        )
    }

    private fun resolveTargetUsers(config: RunConfiguration, warnings: MutableList<String>): List<Int> {
        if (!config.scope.allRunningUsers) return listOf(SYSTEM_USER_ID)
        return gatewayCall { userGateway.getActiveUserIds() }
            .getOrElse { error ->
                warnings.add("Active user query failed, only user $SYSTEM_USER_ID is covered: ${describeError(error)}")
                emptyList()
            }
            .ifEmpty { listOf(SYSTEM_USER_ID) }
    }

    /** Loads once what every stage needs. A cancel request ends the loading early and keeps stages from starting. */
    private fun prepareContext(
        config: RunConfiguration,
        userIds: List<Int>,
        cancellation: RunCancellation,
        warnings: MutableList<String>,
    ): StageExecutionContext {
        val packagesByUser = LinkedHashMap<Int, List<InstalledAppDescriptor>>(userIds.size)
        for (userId in userIds) {
            if (cancellation.shouldStop()) break
            val installed = gatewayCall { packageGateway.getInstalledPackages(userId) }.getOrElse { error ->
                warnings.add("User $userId package query failed: ${describeError(error)}")
                emptyList()
            }
            packagesByUser[userId] = filterPackagesByScope(
                packages = installed,
                scope = config.scope,
                protectedSelfPackageName = selfPackageName,
            )
        }

        val appOpsCatalog = if (cancellation.stoppedWork) {
            emptyList()
        } else {
            gatewayCall { appOpsGateway.discoverAppOps() }.getOrElse { error ->
                warnings.add("AppOps discovery failed: ${describeError(error)}")
                emptyList()
            }
        }

        return StageExecutionContext(
            config = config,
            userIds = userIds,
            packagesByUser = packagesByUser,
            appOpsCatalog = appOpsCatalog,
            appOpsGateway = appOpsGateway,
            permissionDerivedOpCodes = resolveDerivedOps(appOpsCatalog, warnings),
            cancellation = cancellation,
            nowMs = nowMs,
        )
    }

    /** An op whose permission cannot be looked up is treated as derived, the choice that leads to no write. */
    private fun resolveDerivedOps(catalog: List<AppOpDescriptor>, warnings: MutableList<String>): Set<Int> {
        val failedLookups = ArrayList<String>()
        val derived = resolvePermissionDerivedOps(catalog) { permission ->
            gatewayCall { permissionGateway.isDangerousPermission(permission) }.getOrElse { error ->
                failedLookups.add("$permission (${describeError(error)})")
                true
            }
        }
        if (failedLookups.isNotEmpty()) {
            warnings.add(
                "Protection lookup failed for ${failedLookups.size} permission(s), their ops are left untouched; " +
                    "first: ${failedLookups.first()}",
            )
        }
        return derived
    }

    private fun executeStage(
        stage: PermissionStage,
        stageIndex: Int,
        totalStages: Int,
        context: StageExecutionContext,
        onProgress: (StageProgressUpdate) -> Unit,
    ): StageExecutionResult {
        var lastReportedAtMs = 0L
        return stage.execute(context) { userId, processed, total ->
            val now = nowMs()
            if (processed == total || processed == 1 || now - lastReportedAtMs >= PROGRESS_THROTTLE_MS) {
                lastReportedAtMs = now
                onProgress(
                    StageProgressUpdate(
                        stageIndex = stageIndex,
                        totalStages = totalStages,
                        stageId = stage.stageId,
                        currentUserId = userId,
                        processedPackages = processed,
                        totalPackages = total,
                    ),
                )
            }
        }
    }

    private fun flushAppOps(warnings: MutableList<String>): Boolean {
        val flushed = appOpsPersistenceGateway.flushAppOpsSettings()
        if (!flushed) {
            warnings.add("Failed to flush AppOps via 'cmd appops write-settings'; changes remain in RAM.")
        }
        return flushed
    }

    companion object {
        private const val PROGRESS_THROTTLE_MS: Long = 120L

        /** The user every device has, covered when no other user is asked for or can be found. */
        private const val SYSTEM_USER_ID: Int = 0
    }
}
