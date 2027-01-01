package com.zerostudio.idea.editor.api

import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.Cursor

/**
 * ZeroStudio's extensible Sora cursor type.
 *
 * This class intentionally inherits the complete current Sora Cursor behavior unchanged. New
 * ZeroStudio cursor behavior must be added here only when the editor engine integration can keep
 * Content mutation callbacks, IME, rendering and selection semantics consistent.
 */
class ZeroEditorCursor(content: Content) : Cursor(content) {
    /** Refreshes the inherited Sora indexer before remapping this secondary cursor. */
    fun refreshAfterContentMutation() = refreshIndexer()
}

/** Creates Sora Content whose canonical cursor is a ZeroEditorCursor. */
internal class ZeroEditorContent(source: CharSequence) : Content(source) {
    override fun createCursor(): Cursor = ZeroEditorCursor(this)
}
