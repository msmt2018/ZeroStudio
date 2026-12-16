package com.zerostudio.idea.actions.core.context

import java.util.Collections

/**
 * Stable semantic context slots consumed by deterministic and AI-backed Action recommenders.
 *
 * Slots contain bounded metadata only. They must never retain editor, parser, Git or UI objects,
 * and must not embed selected source text or complete diff patches.
 */
enum class ActionSemanticSlotKey {
  SELECTION_RANGE,
  DIAGNOSTIC_ERROR,
  AST_NODE_TYPE,
  GIT_DIFF_HUNK,
}

sealed interface ActionSemanticSlot {
  val key: ActionSemanticSlotKey

  data class SelectionRange(
    val documentId: String,
    val documentVersion: Long,
    val startByteOffset: Long,
    val endByteOffset: Long,
    val startLine: Long? = null,
    val endLine: Long? = null,
  ) : ActionSemanticSlot {
    override val key = ActionSemanticSlotKey.SELECTION_RANGE
    init {
      require(documentId.isNotBlank())
      require(documentVersion >= 0L)
      require(startByteOffset >= 0L && endByteOffset >= startByteOffset)
      require(startLine == null || startLine > 0L)
      require(endLine == null || endLine > 0L)
      require(startLine == null || endLine == null || endLine >= startLine)
    }
  }

  data class DiagnosticError(
    val code: String,
    val message: String,
    val severity: Severity,
    val source: String? = null,
    val startByteOffset: Long? = null,
    val endByteOffset: Long? = null,
  ) : ActionSemanticSlot {
    override val key = ActionSemanticSlotKey.DIAGNOSTIC_ERROR
    enum class Severity { ERROR, WARNING, INFO, HINT }
    init {
      require(code.isNotBlank() && code.length <= 128)
      require(message.isNotBlank() && message.length <= 1024)
      require(source == null || (source.isNotBlank() && source.length <= 128))
      require(startByteOffset == null || startByteOffset >= 0L)
      require(endByteOffset == null || endByteOffset >= 0L)
      require(startByteOffset == null || endByteOffset == null || endByteOffset >= startByteOffset)
    }
  }

  data class AstNodeType(
    val languageId: String,
    val nodeType: String,
    val isNamed: Boolean = true,
    val fieldName: String? = null,
  ) : ActionSemanticSlot {
    override val key = ActionSemanticSlotKey.AST_NODE_TYPE
    init {
      require(languageId.isNotBlank() && languageId.length <= 128)
      require(nodeType.isNotBlank() && nodeType.length <= 256)
      require(fieldName == null || (fieldName.isNotBlank() && fieldName.length <= 128))
    }
  }

  data class GitDiffHunk(
    val baseRevision: String,
    val targetRevision: String,
    val oldStartLine: Long,
    val oldLineCount: Long,
    val newStartLine: Long,
    val newLineCount: Long,
    val changeType: ChangeType,
    val filePath: String? = null,
  ) : ActionSemanticSlot {
    override val key = ActionSemanticSlotKey.GIT_DIFF_HUNK
    enum class ChangeType { ADDED, MODIFIED, DELETED, RENAMED }
    init {
      require(baseRevision.isNotBlank() && baseRevision.length <= 256)
      require(targetRevision.isNotBlank() && targetRevision.length <= 256)
      require(oldStartLine >= 0L && oldLineCount >= 0L)
      require(newStartLine >= 0L && newLineCount >= 0L)
      require(filePath == null || (filePath.isNotBlank() && filePath.length <= 2048))
    }
  }
}

/** Immutable, unique-keyed collection of semantic facts for one ActionContext revision. */
class ActionSemanticContext(slots: Collection<ActionSemanticSlot> = emptyList()) {
  private val byKey: Map<ActionSemanticSlotKey, ActionSemanticSlot> =
    Collections.unmodifiableMap(LinkedHashMap<ActionSemanticSlotKey, ActionSemanticSlot>().apply {
      slots.forEach { slot ->
        require(put(slot.key, slot) == null) { "Duplicate semantic slot: ${slot.key}" }
      }
    })

  val slots: List<ActionSemanticSlot> =
    Collections.unmodifiableList(ActionSemanticSlotKey.entries.mapNotNull(byKey::get))

  operator fun get(key: ActionSemanticSlotKey): ActionSemanticSlot? = byKey[key]

  inline fun <reified T : ActionSemanticSlot> slot(key: ActionSemanticSlotKey): T? =
    this[key] as? T

  override fun equals(other: Any?): Boolean = other is ActionSemanticContext && byKey == other.byKey
  override fun hashCode(): Int = byKey.hashCode()
  override fun toString(): String = "ActionSemanticContext(slots=$slots)"

  companion object {
    val Empty = ActionSemanticContext()
    fun of(vararg slots: ActionSemanticSlot): ActionSemanticContext =
      ActionSemanticContext(slots.toList())
  }
}
