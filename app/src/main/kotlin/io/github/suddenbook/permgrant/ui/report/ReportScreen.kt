package io.github.suddenbook.permgrant.ui.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.R
import io.github.suddenbook.permgrant.model.BatchRunReport
import io.github.suddenbook.permgrant.ui.layout.ContentMaxWidth
import io.github.suddenbook.permgrant.ui.layout.ScreenContentPadding
import io.github.suddenbook.permgrant.ui.layout.contentColumnWidth

/** Displays the structured per-user, per-stage execution or audit report with Copy and Share actions. */
@Composable
fun ReportScreen(
    report: BatchRunReport?,
    contentPadding: PaddingValues,
    onRunAuditFromEmpty: () -> Unit,
    onCopyReport: (BatchRunReport) -> Unit,
    onShareReport: (BatchRunReport) -> Unit,
    modifier: Modifier = Modifier,
    canRunAudit: Boolean = true,
) {
    if (report == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = ContentMaxWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "No report yet",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Run a read-only Audit to inspect pending permissions across active users, or run Grant all from the Control tab.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onRunAuditFromEmpty,
                    enabled = canRunAudit,
                ) {
                    Text(text = "Run audit")
                }
            }
        }
        return
    }

    val totalActionable = report.stageResults.sumOf { it.totalActionable() }
    val totalClean = report.stageResults.sumOf { it.totalAlreadyClean() }
    val totalFailed = report.stageResults.sumOf { it.totalFailed() }
    val modeHeading = if (report.dryRun) "Audit summary (dry run)" else "Grant execution summary"
    val actionWord = if (report.dryRun) "pending" else "updated"
    val listPadding = remember(contentPadding) { contentPadding + ScreenContentPadding }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = listPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "summary_header", contentType = "summary") {
            Surface(
                modifier = Modifier.contentColumnWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = modeHeading,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "$totalActionable $actionWord · $totalClean already clean · $totalFailed failed",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    val flushNote = when {
                        report.dryRun -> "Read-only scan"
                        report.appOpsFlushed -> "AppOps flushed to disk"
                        else -> "AppOps flush incomplete"
                    }
                    Text(
                        text = "Users ${report.userIds.joinToString(", ")} · " +
                            "${report.totalElapsedMs} ms · $flushNote" +
                            (if (report.cancelled) " · Cancelled" else "") +
                            (if (report.aborted) " · Aborted" else ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        item(key = "report_actions", contentType = "actions") {
            Row(
                modifier = Modifier.contentColumnWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = { onCopyReport(report) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_content_copy),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Copy log",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }

                OutlinedButton(
                    onClick = { onShareReport(report) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_share),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Share",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }

        if (report.warnings.isNotEmpty()) {
            item(key = "warnings", contentType = "warnings") {
                Surface(
                    modifier = Modifier.contentColumnWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Warnings",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() },
                        )
                        for (warning in report.warnings) {
                            Text(
                                text = "• $warning",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }

        items(
            items = report.stageResults,
            key = { it.stageId.name },
            contentType = { "stage_report" },
        ) { stageResult ->
            StageReportSection(
                stageResult = stageResult,
                reportTimestampEpochMs = report.timestampEpochMs,
                modifier = Modifier.contentColumnWidth(),
            )
        }
    }
}
