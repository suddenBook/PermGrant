package io.github.suddenbook.permgrant.ui.report

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.R
import io.github.suddenbook.permgrant.model.StageExecutionResult

/**
 * Displays expandable per-user metrics, op breakdowns, and failure diagnostics for a single stage.
 *
 * Whether the section is open belongs to one stage of one report: the next report starts from its own default, open
 * when it has failures or pending items.
 */
@Composable
fun StageReportSection(
    stageResult: StageExecutionResult,
    reportTimestampEpochMs: Long,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(
        reportTimestampEpochMs,
        stageResult.stageId,
        saver = expandedSaver(reportTimestampEpochMs),
    ) {
        mutableStateOf(stageResult.totalFailed() > 0 || stageResult.totalActionable() > 0)
    }
    val actionWord = if (stageResult.dryRun) "pending" else "updated"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = if (expanded) "collapse details" else "expand details",
                        role = Role.Button,
                    ) { expanded = !expanded }
                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stageResult.stageId.displayName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${stageResult.totalActionable()} $actionWord · " +
                            "${stageResult.totalAlreadyClean()} clean · " +
                            "${stageResult.totalFailed()} failed · " +
                            "${stageResult.elapsedMs} ms",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (stageResult.totalFailed() > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                // Decorative: the state description and the click label of the row already say what it shows.
                Icon(
                    painter = painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                    contentDescription = null,
                )
            }

            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (userMetrics in stageResult.perUserMetrics) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "User ${userMetrics.userId} (${userMetrics.packagesEvaluated} packages)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics { heading() },
                            )

                            val details = buildList {
                                add("$actionWord: ${userMetrics.actionableCount}")
                                add("clean: ${userMetrics.alreadyCleanCount}")
                                if (userMetrics.allowlistedCount > 0) {
                                    add("allowlisted: ${userMetrics.allowlistedCount}")
                                }
                                if (userMetrics.flagsClearedCount > 0) {
                                    add("flags cleared: ${userMetrics.flagsClearedCount}")
                                }
                                if (userMetrics.uidConflictsFixedCount > 0) {
                                    add("UID conflicts fixed: ${userMetrics.uidConflictsFixedCount}")
                                }
                                if (userMetrics.expectedSkippedCount > 0) {
                                    add("skipped (expected): ${userMetrics.expectedSkippedCount}")
                                }
                                if (userMetrics.failedCount > 0) {
                                    add("failed: ${userMetrics.failedCount}")
                                }
                            }.joinToString(" · ")

                            Text(
                                text = details,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (userMetrics.breakdownByKey.isNotEmpty()) {
                                val topItems = userMetrics.breakdownByKey.entries
                                    .sortedByDescending { it.value }
                                    .take(12)
                                    .joinToString("\n") { (key, count) -> "  $key: $count" }
                                Text(
                                    text = topItems,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (userMetrics.errorSamples.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    for (err in userMetrics.errorSamples.take(8)) {
                                        Text(
                                            text = "Error: $err",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Saves the open state together with the report it was chosen for.
 *
 * Restoring ignores the inputs of [rememberSaveable], so without the check a value kept for one report would come
 * back under the next one when the Report tab is opened again.
 */
private fun expandedSaver(reportTimestampEpochMs: Long): Saver<MutableState<Boolean>, Any> =
    listSaver<MutableState<Boolean>, Any>(
        save = { listOf(reportTimestampEpochMs, it.value) },
        restore = { saved ->
            if (saved[0] == reportTimestampEpochMs) mutableStateOf(saved[1] as Boolean) else null
        },
    )
