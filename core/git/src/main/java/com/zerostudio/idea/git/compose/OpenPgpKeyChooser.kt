package com.zerostudio.idea.git.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.git.R
import com.zerostudio.idea.git.signing.OpenPgpClient
import com.zerostudio.idea.git.signing.OpenPgpProvider
import com.zerostudio.idea.git.signing.formatKeyId
import com.zerostudio.idea.git.style.MyStyleKt
import com.zerostudio.idea.git.utils.ActivityUtil
import com.zerostudio.idea.git.utils.Msg
import com.zerostudio.idea.git.utils.MyLog
import com.zerostudio.idea.git.utils.doJobThenOffLoading

private const val TAG = "OpenPgpKeyChooser"

const val OPENKEYCHAIN_URL = "https://www.openkeychain.org"

/** "None (signing is off)" or the key id, for showing a key setting */
@Composable
fun signingKeyText(keyId: Long): String =
    if (keyId == 0L) stringResource(R.string.signing_key_none) else formatKeyId(keyId)

/**
 * Choice of the OpenPGP app and of its signing key, for a commit signing setting.
 * No key means no signing, so there is no separate switch: [keyId] 0 is "None".
 *
 * Must be inside a selection container to make its text selectable, the link works in or out of one.
 */
@Composable
fun OpenPgpKeyChooser(
    providers: List<OpenPgpProvider>,
    providerPackage: MutableState<String>,
    keyId: MutableLongState,
) {
    val context = LocalContext.current
    val selectingKey = remember { mutableStateOf(false) }
    val providerInstalled = providers.any { it.packageName == providerPackage.value }

    if (providers.isEmpty()) {
        Text(stringResource(R.string.openpgp_no_provider))
    } else {
        Text(stringResource(R.string.openpgp_provider), fontWeight = FontWeight.Bold)

        providers.forEach { provider ->
            val selected = provider.packageName == providerPackage.value
            Text(
                text = (if (selected) "● " else "○ ") + "${provider.label} (${provider.packageName})",
                modifier = Modifier.clickable {
                    if (!selected) {
                        providerPackage.value = provider.packageName
                        // key ids belong to the provider
                        keyId.longValue = 0L
                    }
                }.padding(vertical = 8.dp),
            )
        }

        Spacer(Modifier.height(10.dp))

        Text(stringResource(R.string.signing_key) + ": " + signingKeyText(keyId.longValue))

        Text(
            text = stringResource(R.string.select_key),
            fontWeight = FontWeight.Bold,
            color = MyStyleKt.ClickableText.getColor(),
            modifier = Modifier.clickable {
                if (providerInstalled && !selectingKey.value) {
                    selectingKey.value = true
                    val targetProvider = providerPackage.value

                    doJobThenOffLoading {
                        try {
                            val newKeyId = OpenPgpClient(context, targetProvider).selectSignKeyId()
                            if (targetProvider == providerPackage.value) {
                                keyId.longValue = newKeyId
                            }
                        } catch (e: Exception) {
                            MyLog.e(TAG, "#selectSignKeyId err: ${e.stackTraceToString()}")
                            Msg.requireShowLongDuration(e.message ?: "select key failed")
                        } finally {
                            selectingKey.value = false
                        }
                    }
                }
            }.padding(vertical = 8.dp),
        )

        if (keyId.longValue != 0L) {
            Text(
                text = stringResource(R.string.clear_key),
                fontWeight = FontWeight.Bold,
                color = MyStyleKt.ClickableText.getColor(),
                modifier = Modifier.clickable { keyId.longValue = 0L }.padding(vertical = 8.dp),
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    // so that users know where to get the app
    Text(stringResource(R.string.openpgp_get_app))
    Text(
        text = OPENKEYCHAIN_URL,
        color = MyStyleKt.ClickableText.getColor(),
        modifier = Modifier.clickable {
            try {
                ActivityUtil.openUrl(context, OPENKEYCHAIN_URL)
            } catch (e: Exception) {
                MyLog.e(TAG, "open $OPENKEYCHAIN_URL err: ${e.stackTraceToString()}")
                Msg.requireShowLongDuration(e.localizedMessage ?: "open link failed")
            }
        }.padding(vertical = 8.dp),
    )
}
