package com.zerostudio.idea.editor.api

/**
 * Persistable multi-cursor preferences. This contract does not enable multi-cursor editing yet.
 * The feature remains unavailable until the Sora input, rendering and edit pipelines support the
 * complete secondary-cursor lifecycle.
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
