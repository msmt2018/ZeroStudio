@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.zerostudio.idea.shell.wifi_adb_shell.presentation.component.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerostudio.idea.adb.connection.R
import com.zerostudio.idea.core.presentation.components.haptic.withHaptic
import com.zerostudio.idea.core.presentation.components.text.AutoResizeableText
import com.zerostudio.idea.core.presentation.components.text.BulletPointsTextLayout
import com.zerostudio.idea.core.utils.splitStringToLines

/**
 * Dialog shown when QR or manual pairing connection fails
 * (after pairing succeeds but connection to the device fails)
 */
@Composable
fun PairConnectFailedDialog(
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = { onDismiss() },
        properties = DialogProperties(dismissOnClickOutside = true)
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 8.dp,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = modifier
                    .padding(24.dp)
                    .widthIn(min = 280.dp)
            ) {
                AutoResizeableText(
                    text = stringResource(R.string.connection_failed),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Spacer(modifier = Modifier.height(20.dp))

                AutoResizeableText(
                    text = stringResource(R.string.possible_reasons) + ":",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.height(15.dp))

                BulletPointsTextLayout(
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    textLines = splitStringToLines(stringResource(R.string.pair_connect_failed_message)),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                )

                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = withHaptic { onDismiss() },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AutoResizeableText(
                        text = stringResource(R.string.dismiss),
                    )
                }
            }
        }
    }
}
