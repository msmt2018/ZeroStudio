package com.zerostudio.idea.git.syntaxhighlight.base

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.zerostudio.idea.git.R
import com.zerostudio.idea.git.settings.SettingsUtil

object PLFont {
    // nl 是 no-ligature，非连体字
    // nl is no-ligature
    val codeFontResId = R.font.jb_mono_nl_regular
    val codeFont = FontFamily(Font(codeFontResId))

    fun editorCodeFont() = if(SettingsUtil.isEditorUseSystemFonts()) null else codeFont
    fun diffCodeFont() = if(SettingsUtil.isDiffUseSystemFonts()) null else codeFont

}
