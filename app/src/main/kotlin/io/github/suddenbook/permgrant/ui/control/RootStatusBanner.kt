package io.github.suddenbook.permgrant.ui.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suddenbook.permgrant.R
import io.github.suddenbook.permgrant.data.RootConnectionState

/** Displays the live privileged RootService status (backend, API level, users, ECM, HyperOS) or retry action. */
@Composable
fun RootStatusBanner(
    rootState: RootConnectionState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (rootState) {
        is RootConnectionState.Connected -> MaterialTheme.colorScheme.secondaryContainer
        is RootConnectionState.Unavailable -> MaterialTheme.colorScheme.errorContainer
        RootConnectionState.Checking -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (rootState) {
        is RootConnectionState.Connected -> MaterialTheme.colorScheme.onSecondaryContainer
        is RootConnectionState.Unavailable -> MaterialTheme.colorScheme.onErrorContainer
        RootConnectionState.Checking -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        // One node for the whole status, so a change of root state is announced once and in full, without
        // interrupting what is being read.
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (rootState) {
                RootConnectionState.Checking -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = contentColor,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Checking root session",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Connecting to privileged RootService",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                is RootConnectionState.Connected -> {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_circle),
                        contentDescription = "Root connected",
                        modifier = Modifier.size(24.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${rootState.info.rootBackendName} · uid ${rootState.info.uid}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val ecmText = if (rootState.info.ecmSupported) "ECM active" else "Legacy restricted"
                        val vendorText = rootState.info.hyperOs?.let { " · ${it.description}" }.orEmpty()
                        Text(
                            text = "Android ${rootState.info.androidRelease} (API ${rootState.info.sdkInt}) · " +
                                "Users ${rootState.info.activeUserIds.joinToString(", ")} · $ecmText$vendorText",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                is RootConnectionState.Unavailable -> {
                    Icon(
                        painter = painterResource(R.drawable.ic_error),
                        contentDescription = "Root unavailable",
                        modifier = Modifier.size(24.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Root access required",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = rootState.reason,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    TextButton(onClick = onRetry) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Retry",
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
