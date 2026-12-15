package com.zerostudio.idea.editorcore.actions

/**
 * Host-owned access to the platform plain-text clipboard.
 *
 * Implementations must perform platform clipboard access on the required dispatcher, return an
 * immutable text snapshot, and propagate coroutine cancellation. They must not retain an editor
 * session, Activity, View or Composition. The editor runtime enforces its own UTF-8 byte budget
 * before copying or inserting clipboard text.
 */
interface EditorClipboardPort {
  /**
   * Reads plain text only when its complete UTF-8 representation fits [maxBytes]. Implementations
   * must stop before joining/retaining an over-budget multi-item clip and return null for absent,
   * non-text, malformed or over-budget content.
   */
  suspend fun readPlainText(maxBytes: Int): String?

  suspend fun writePlainText(text: String)
}
