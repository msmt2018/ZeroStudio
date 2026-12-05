package com.zerostudio.idea.git.settings.util

import androidx.compose.runtime.MutableState
import com.zerostudio.idea.git.settings.SettingsUtil

object EditorSettingsUtil {

    fun updateDisableSoftKb(newValue:Boolean, state: MutableState<Boolean>?) {
        state?.value = newValue

        SettingsUtil.update {
            it.editor.disableSoftwareKeyboard = newValue
        }
    }
}
