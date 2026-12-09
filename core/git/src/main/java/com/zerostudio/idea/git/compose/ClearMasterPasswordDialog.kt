package com.zerostudio.idea.git.compose

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.zerostudio.idea.git.R
import com.zerostudio.idea.git.style.MyStyleKt
import com.zerostudio.idea.git.utils.doJobThenOffLoading
import com.zerostudio.idea.git.utils.encrypt.MasterPassUtil

@Composable
fun ClearMasterPasswordDialog(
    onCancel:()->Unit,
    onOk:()->Unit
) {
    ConfirmDialog2(
        title = stringResource(R.string.clear_master_password),
        requireShowTextCompose = true,
        textCompose = {
            MySelectionContainer {
                ScrollableColumn {
                    Text(stringResource(R.string.clear_master_password_confirm))
                }
            }
        },
        okBtnText = stringResource(R.string.clear_master_password_ok_text),
        okTextColor = MyStyleKt.TextColor.danger(),
        onCancel = onCancel
    ) {
        doJobThenOffLoading {
            MasterPassUtil.clear()
            onOk()
        }
    }
}
