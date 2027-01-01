package com.zerostudio.idea.editorcore.app

import com.zerostudio.idea.editor.api.ZeroEditorSettings

/**
 * Applies the editor's explicit save-format preferences without collapsing intentional blank lines.
 * Existing line separators are normalized to the selected document separator.
 */
internal object EditorDocumentSaveNormalizer {
    fun normalize(source: String, settings: ZeroEditorSettings): String {
        val separator = settings.lineEnding.separator.content
        val result = StringBuilder(source.length + separator.length)
        var lineStart = 0
        var index = 0

        while (index < source.length) {
            val character = source[index]
            if (character != '\r' && character != '\n') {
                index++
                continue
            }

            var lineEnd = index
            if (settings.trimTrailingWhitespace) {
                while (lineEnd > lineStart && (source[lineEnd - 1] == ' ' || source[lineEnd - 1] == '\t')) {
                    lineEnd--
                }
            }
            result.append(source, lineStart, lineEnd)
            if (character == '\r' && index + 1 < source.length && source[index + 1] == '\n') {
                index++
            }
            result.append(separator)
            index++
            lineStart = index
        }

        var finalLineEnd = source.length
        if (settings.trimTrailingWhitespace) {
            while (finalLineEnd > lineStart &&
                (source[finalLineEnd - 1] == ' ' || source[finalLineEnd - 1] == '\t')
            ) {
                finalLineEnd--
            }
        }
        result.append(source, lineStart, finalLineEnd)

        if (settings.insertFinalNewline && !result.endsWith(separator)) {
            result.append(separator)
        }
        return result.toString()
    }
}
