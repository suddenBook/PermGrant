package io.github.suddenbook.permgrant.root.engine

import io.github.suddenbook.permgrant.core.filterPackagesByScope
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.model.InstalledAppDescriptor
import io.github.suddenbook.permgrant.model.RunConfiguration
import io.github.suddenbook.permgrant.model.StageExecutionResult
import io.github.suddenbook.permgrant.model.StageProgressUpdate
import io.github.suddenbook.permgrant.root.gateway.AppOpsGateway
import io.github.suddenbook.permgrant.root.gateway.AppOpsPersistenceGateway
import io.github.suddenbook.permgrant.root.gateway.PackageGateway
import io.github.suddenbook.permgrant.root.gateway.UserGateway

/**
 * Orchestrates all enabled permission stages across active Android user profiles with live progress,
 * cooperative cancellation, and automatic AppOps disk flushing after mutating runs.
 */
class BatchPermissionEngine(
    private val userGateway: UserGateway,
    private val packageGateway: PackageGateway,
    private val appOpsGateway: AppOpsGateway,
    private val appOpsPersistenceGateway: AppOpsPersistenceGateway,
    private val stages: List<PermissionStage>,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val selfPackageName: String? = null,
) {
    /**
     * Runs either a read-only audit or a full mutating permission grant pass for enabled stages.
     *
     * @param config Selected scope filters, stage switches, and dryRun flag (shape: scalar RunConfiguration, units: configuration record).
     * @param isCancelled Cooperative cancellation check polled across stages and packages (shape: function () -> Boolean, units: predicate).
     * @param onProgress Streaming progress sink forwarded to the UI (shape: function (StageProgressUpdate) -> Unit, units: progress event).
     * @return Complete structured execution report across users and stages (shape: scalar BatchRunReport, units: report record).
     */
    fun execute(
        config: RunConfiguration,
        isCancelled: () -> Boolean = { false },
        onProgress: (StageProgressUpdate) -> Unit = {},
    ): BatchRunReport {
        val runStartMs = nowMs()
        val warnings = ArrayList<String>()

        val targetUserIds = if (config.scope.allRunningUsers) {
            userGateway.getActiveUserIds().ifEmpty { listOf(0) }
        } else {
            listOf(0)
        }

        val packagesByUser = LinkedHashMap<Int, List<InstalledAppDescriptor>>(targetUserIds.size)
        for (userId in targetUserIds) {
            if (isCancelled()) break
            val installed = runCatching {
                packageGateway.getInstalledPackages(userId)
            }.getOrElse { err ->
                warnings.add("User $userId package query failed: ${err.javaClass.simpleName}: ${err.message}")
                emptyList()
            }
            packagesByUser[userId] = filterPackagesByScope(
                packages = installed,
                scope = config.scope,
                protectedSelfPackageName = selfPackageName,
            )
        }

        val appOpsCatalog = runCatching {
            appOpsGateway.discoverAppOps()
        }.getOrElse { err ->
            warnings.add("AppOps discovery failed: ${err.javaClass.simpleName}: ${err.message}")
            emptyList()
        }

        val enabledStages = stages.filter { stage -> config.stages.isStageEnabled(stage.stageId) }
        val executionContext = StageExecutionContext(
            config = config,
            userIds = targetUserIds,
            packagesByUser = packagesByUser,
            appOpsCatalog = appOpsCatalog,
            isCancelled = isCancelled,
            nowMs = nowMs,
        )

        val stageResults = ArrayList<StageExecutionResult>(enabledStages.size)
        enabledStages.forEachIndexed { stageIndex, stage ->
            if (isCancelled()) return@forEachIndexed
            var lastReportedAtMs = 0L
            val result = stage.execute(executionContext) { userId, processed, total ->
                val now = nowMs()
                if (processed == total || processed == 1 || now - lastReportedAtMs >= PROGRESS_THROTTLE_MS) {
                    lastReportedAtMs = now
                    onProgress(
                        StageProgressUpdate(
                            stageIndex = stageIndex,
                            totalStages = enabledStages.size,
                            stageId = stage.stageId,
                            currentUserId = userId,
                            processedPackages = processed,
                            totalPackages = total,
                        ),
                    )
                }
            }
            stageResults.add(result)
        }

        val flushed = if (!config.dryRun && stageResults.isNotEmpty()) {
            appOpsPersistenceGateway.flushAppOpsSettings().also { ok ->
                if (!ok) {
                    warnings.add("Failed to flush AppOps via 'cmd appops write-settings'; changes remain in RAM.")
                }
            }
        } else {
            false
        }

        val finishedAtMs = nowMs()
        return BatchRunReport(
            timestampEpochMs = finishedAtMs,
            dryRun = config.dryRun,
            cancelled = isCancelled(),
            totalElapsedMs = (finishedAtMs - runStartMs).coerceAtLeast(0L),
            userIds = targetUserIds,
            stageResults = stageResults,
            appOpsFlushed = flushed,
            warnings = warnings,
        )
    }

    companion object {
        private const val PROGRESS_THROTTLE_MS: Long = 120L
    }
}
