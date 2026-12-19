package io.github.suddenbook.permgrant.core

import io.github.suddenbook.permgrant.model.BatchRunReport
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Formats a completed audit or grant report into deterministic plain text for copy and share actions.
 *
 * @param report Completed batch run report to render (shape: scalar BatchRunReport, units: report record).
 * @return Multi-line human-readable report suitable for bug reports or logs (shape: scalar String, units: UTF-8 text).
 */
fun formatBatchRunReportText(report: BatchRunReport): String {
    val formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.systemDefault())
    val timestampText = formatter.format(Instant.ofEpochMilli(report.timestampEpochMs))
    val modeLabel = if (report.dryRun) "AUDIT (DRY RUN)" else "GRANT EXECUTION"
    val actionLabel = if (report.dryRun) "pending" else "applied"

    return buildString {
        appendLine("PermGrant Report — $modeLabel")
        appendLine("Timestamp: $timestampText")
        appendLine("Users: ${report.userIds.joinToString(", ")}")
        appendLine("Elapsed: ${report.totalElapsedMs} ms")
        if (report.cancelled) {
            appendLine("Status: CANCELLED")
        }
        if (!report.dryRun) {
            appendLine("AppOps persisted: ${if (report.appOpsFlushed) "yes" else "no"}")
        }
        if (report.warnings.isNotEmpty()) {
            appendLine("Warnings:")
            report.warnings.forEach { warning -> appendLine("  - $warning") }
        }

        for (stage in report.stageResults) {
            appendLine()
            appendLine("=== ${stage.stageId.displayName} (${stage.elapsedMs} ms) ===")
            for (userMetrics in stage.perUserMetrics) {
                append("  User ${userMetrics.userId}: ")
                append("pkgs=${userMetrics.packagesEvaluated}, ")
                append("$actionLabel=${userMetrics.actionableCount}, ")
                append("clean=${userMetrics.alreadyCleanCount}")
                if (userMetrics.allowlistedCount > 0) {
                    append(", allowlisted=${userMetrics.allowlistedCount}")
                }
                if (userMetrics.flagsClearedCount > 0) {
                    append(", flagsCleared=${userMetrics.flagsClearedCount}")
                }
                if (userMetrics.uidConflictsFixedCount > 0) {
                    append(", uidFixed=${userMetrics.uidConflictsFixedCount}")
                }
                if (userMetrics.expectedSkippedCount > 0) {
                    append(", skipped=${userMetrics.expectedSkippedCount}")
                }
                appendLine(", failed=${userMetrics.failedCount}")

                if (userMetrics.breakdownByKey.isNotEmpty()) {
                    userMetrics.breakdownByKey.toSortedMap().forEach { (key, count) ->
                        appendLine("    $key: $count")
                    }
                }
                userMetrics.errorSamples.forEach { err ->
                    appendLine("    ERR: $err")
                }
            }
        }
    }.trimEnd()
}
