package io.github.suddenbook.permgrant.ui.control

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import io.github.suddenbook.permgrant.R

/**
 * Tells the user that the stored settings were unreadable and have been replaced by the defaults.
 *
 * It cannot be dismissed by tapping outside: the defaults exclude no app, so a run started without noticing would
 * change apps the user had deliberately left out.
 */
@Composable
fun SettingsResetDialog(
    onAcknowledge: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_warning),
                contentDescription = null,
            )
        },
        title = {
            Text(text = "Settings were reset")
        },
        text = {
            Text(
                text = "The saved settings could not be read and were replaced by the defaults. " +
                    "Every exclusion is gone.\n\n" +
                    "Check the scope, the stages and the Exclusions tab before you run anything.",
            )
        },
        confirmButton = {
            Button(onClick = onAcknowledge) {
                Text(text = "I will check them")
            }
        },
    )
}
