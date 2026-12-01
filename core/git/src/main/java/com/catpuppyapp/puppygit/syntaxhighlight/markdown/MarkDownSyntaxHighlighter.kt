package com.catpuppyapp.puppygit.syntaxhighlight.markdown

import androidx.compose.ui.text.AnnotatedString

/**
 * Markdown preview text adapter.
 * grammar-based grammar analysis is removed; original text is delivered unchanged.
 */
class MarkDownSyntaxHighlighter(
    val text: String,
    val onReceive: (AnnotatedString) -> Unit,
) {
    fun getTextLines() = text.lines()
    fun analyze() = onReceive(AnnotatedString(text))
    fun release() = Unit
    fun cleanOldLanguage() = Unit
}
