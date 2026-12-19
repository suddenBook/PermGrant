package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.R
import io.github.suddenbook.permgrant.model.StageProgressUpdate

/** Renders the primary Grant All and secondary Audit (Dry Run) action buttons plus live run progress. */
@Composable
fun ActionBarSection(
    canExecute: Boolean,
    isRunning: Boolean,
    activeRunDryRun: Boolean,
    progress: () -> StageProgressUpdate?,
    onGrantAll: () -> Unit,
    onAudit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!isRunning) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onGrantAll,
                    enabled = canExecute,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_done_all),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Grant all",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }

                FilledTonalButton(
                    onClick = onAudit,
                    enabled = canExecute,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fact_check),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Audit",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        } else {
            RunProgress(progress = progress, dryRun = activeRunDryRun)

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Cancel",
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

/**
 * Status line and bar of the active run.
 *
 * The only place that reads the progress, so its frequent updates recompose nothing but these two elements. The line
 * is deliberately not a live region: it changes several times a second.
 */
@Composable
private fun RunProgress(
    progress: () -> StageProgressUpdate?,
    dryRun: Boolean,
) {
    val current = progress()
    val modePrefix = if (dryRun) "Auditing" else "Granting"
    val statusLine = if (current != null) {
        "$modePrefix ${current.stageIndex + 1}/${current.totalStages}: " +
            "${current.stageId.displayName} (User ${current.currentUserId} · " +
            "${current.processedPackages}/${current.totalPackages})"
    } else {
        "$modePrefix enabled stages..."
    }

    Text(
        text = statusLine,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (current != null && current.totalStages > 0 && current.totalPackages > 0) {
        val stageWeight = 1f / current.totalStages.toFloat()
        val withinStage = current.processedPackages.toFloat() / current.totalPackages.toFloat()
        val fraction = (current.stageIndex * stageWeight + withinStage * stageWeight).coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}
