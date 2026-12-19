package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.model.StageProgressUpdate

/**
 * Renders the primary Grant All and secondary Audit (Dry Run) action buttons plus live run progress.
 *
 * @param canExecute True when root is connected and at least one stage is enabled (shape: scalar Boolean, units: flag).
 * @param isRunning True when an Audit or Grant pass is actively executing (shape: scalar Boolean, units: flag).
 * @param activeRunDryRun True if the active run is read-only Audit (shape: scalar Boolean, units: flag).
 * @param progress Latest stage progress snapshot or null while starting (shape: nullable scalar StageProgressUpdate, units: progress record).
 * @param onGrantAll Callback triggered on primary Grant All press (shape: function () -> Unit, units: UI callback).
 * @param onAudit Callback triggered on secondary Audit press (shape: function () -> Unit, units: UI callback).
 * @param onCancel Callback triggered when user cancels an active run (shape: function () -> Unit, units: UI callback).
 * @param modifier Optional Compose modifier (shape: scalar Modifier, units: layout modifier).
 */
@Composable
fun ActionBarSection(
    canExecute: Boolean,
    isRunning: Boolean,
    activeRunDryRun: Boolean,
    progress: StageProgressUpdate?,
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
                        imageVector = Icons.Outlined.DoneAll,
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
                        imageVector = Icons.AutoMirrored.Outlined.FactCheck,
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
            val modePrefix = if (activeRunDryRun) "Auditing" else "Granting"
            val statusLine = if (progress != null) {
                "$modePrefix ${progress.stageIndex + 1}/${progress.totalStages}: " +
                    "${progress.stageId.displayName} (User ${progress.currentUserId} · " +
                    "${progress.processedPackages}/${progress.totalPackages})"
            } else {
                "$modePrefix enabled stages..."
            }

            Text(
                text = statusLine,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (progress != null && progress.totalStages > 0 && progress.totalPackages > 0) {
                val stageWeight = 1f / progress.totalStages.toFloat()
                val withinStage = progress.processedPackages.toFloat() / progress.totalPackages.toFloat()
                val fraction = (progress.stageIndex * stageWeight + withinStage * stageWeight).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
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
