package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.DocumentReloadResult
import com.zerostudio.idea.editor.api.document.EditorDocument

/**
 * Host adapter for an atomic storage replacement. Implementations must leave target
 * unchanged when preparation/validation fails and must not close replacement before swap.
 */
fun interface DocumentReloadTransaction {
  suspend fun replaceAtomically(
    target: EditorDocument,
    replacement: EditorDocument,
  ): DocumentReloadResult
}