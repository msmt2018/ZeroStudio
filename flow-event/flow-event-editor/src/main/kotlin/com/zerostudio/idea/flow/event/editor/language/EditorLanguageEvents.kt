package com.zerostudio.idea.flow.event.editor.language

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.LanguageConfigRevision
import com.zerostudio.idea.flow.event.core.api.Event

@JvmInline
public value class LanguageId(public val value: String) {
  init {
    require(value.isNotBlank()) { "LanguageId must not be blank" }
    require(value.length <= 128) { "LanguageId must be at most 128 characters" }
  }
}

public sealed interface EditorLanguageEvent : Event

public data class LanguageChanged(
  public val documentId: DocumentId,
  public val languageId: LanguageId,
  public val configRevision: LanguageConfigRevision,
) : EditorLanguageEvent

public data class LanguageConfigurationChanged(
  public val documentId: DocumentId,
  public val languageId: LanguageId,
  public val configRevision: LanguageConfigRevision,
) : EditorLanguageEvent
