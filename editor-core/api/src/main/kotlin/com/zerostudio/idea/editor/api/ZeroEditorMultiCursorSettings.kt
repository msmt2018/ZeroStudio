package com.zerostudio.idea.editor.api

/**
 * Persistable settings for ZeroEditor multi-cursor editing.
 *
 * ZeroEditor owns secondary cursor rendering and synchronizes IME commits and backspace edits
 * through Sora Content. Cursor count includes the primary cursor.
 */
data class ZeroEditorMultiCursorSettings(
    val enabled: Boolean = false,
    val maximumCursorCount: Int = 32,
    val showManagementActions: Boolean = true,
    val allowColumnSelection: Boolean = false,
) {
    init {
        require(maximumCursorCount in MINIMUM_CURSOR_COUNT..MAXIMUM_CURSOR_COUNT) {
            "maximumCursorCount must be between $MINIMUM_CURSOR_COUNT and $MAXIMUM_CURSOR_COUNT"
        }
    }

    companion object {
        const val MINIMUM_CURSOR_COUNT = 2
        const val MAXIMUM_CURSOR_COUNT = 256
    }
}
