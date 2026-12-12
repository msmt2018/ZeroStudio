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
  suspend fun readPlainText(): String?

  suspend fun writePlainText(text: String)
}
