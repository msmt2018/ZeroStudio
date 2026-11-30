package com.catpuppyapp.puppygit.syntaxhighlight.base

import androidx.compose.ui.graphics.Color

/** Background colors used by diff and file-editor surfaces. */
object PLTheme {
    val BG_DARK = Color(0xFF131313)
    val BG_LIGHT = Color(0xFFF7F7F7)
    fun getBackground(inDarkTheme: Boolean) = if (inDarkTheme) BG_DARK else BG_LIGHT
}
