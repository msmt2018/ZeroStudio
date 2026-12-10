package com.zerostudio.idea.editor.api.extension

import com.zerostudio.idea.editor.api.command.EditorCommandHandler
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageSession
import com.zerostudio.idea.editor.api.session.EditorSession

interface EditorExtension {
  val id: String
  val displayName: String
  val priority: Int get() = 0
  fun createLanguageSession(descriptor: LanguageDescriptor, session: EditorSession): LanguageSession? = null
  fun commandHandlers(session: EditorSession): List<EditorCommandHandler> = emptyList()
}

data class EditorExtensionDescriptor(
  val id: String,
  val version: String,
  val requiredCapabilities: Set<String> = emptySet(),
)
