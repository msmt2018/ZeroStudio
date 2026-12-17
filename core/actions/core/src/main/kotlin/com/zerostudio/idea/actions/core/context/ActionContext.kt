package com.zerostudio.idea.actions.core.context

import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import java.net.URI
import java.util.Collections

/** Values admitted into ActionContext are immutable domain values, never UI object references. */
sealed interface ActionValue {
  data class Text(val value: String) : ActionValue
  data class Flag(val value: Boolean) : ActionValue
  data class Integer(val value: Long) : ActionValue
  data class Decimal(val value: Double) : ActionValue {
    init {
      require(value.isFinite()) { "Decimal context values must be finite" }
    }
  }

  class TextList private constructor(values: Collection<String>) : ActionValue {
    val values: List<String> = Collections.unmodifiableList(values.toList())

    override fun equals(other: Any?): Boolean = other is TextList && values == other.values
    override fun hashCode(): Int = values.hashCode()
    override fun toString(): String = "TextList(values=$values)"

    companion object {
      fun copyOf(values: Collection<String>): TextList = TextList(values)
    }
  }
}

/**
 * Immutable document identity and version captured for an action evaluation.
 *
 * Offsets and lengths use the editor's canonical UTF-8 byte coordinate space and 64-bit range.
 * The snapshot contains metadata only; it never retains document text or a document/session
 * implementation object.
 */
data class ActionDocumentSnapshot(
  val documentId: String,
  val version: Long,
  val byteLength: Long,
  val lineCount: Long,
  val isReadOnly: Boolean,
) {
  init {
    require(documentId.isNotBlank()) { "Action document identity cannot be blank" }
    require(version >= 0L) { "Action document version cannot be negative" }
    require(byteLength >= 0L) { "Action document byte length cannot be negative" }
    require(lineCount > 0L) { "An action document snapshot must contain at least one logical line" }
  }
}

/**
 * Primary selection endpoints bound to one immutable document version.
 *
 * [documentId] and [documentVersion] must identify the exact [ActionDocumentSnapshot] carried
 * by the enclosing [ActionContext]. This prevents an otherwise numerically valid selection from
 * being applied to a different document that happens to have the same version number.
 * Anchor/active order is preserved to retain selection direction. All offsets are canonical
 * UTF-8 byte offsets, not UTF-16 indices, code points, grapheme indices, line/column positions,
 * or pixel coordinates. Selected text is deliberately not embedded: action contexts remain
 * bounded metadata snapshots and handlers must request bounded text through their host gateway.
 */
data class ActionSelectionSnapshot(
  val documentId: String,
  val documentVersion: Long,
  val anchorByteOffset: Long,
  val activeByteOffset: Long,
) {
  init {
    require(documentId.isNotBlank()) { "Selection document identity cannot be blank" }
    require(documentVersion >= 0L) { "Selection document version cannot be negative" }
    require(anchorByteOffset >= 0L) { "Selection anchor cannot be negative" }
    require(activeByteOffset >= 0L) { "Selection active offset cannot be negative" }
  }

  val startByteOffset: Long get() = minOf(anchorByteOffset, activeByteOffset)
  val endByteOffset: Long get() = maxOf(anchorByteOffset, activeByteOffset)
  val selectedByteLength: Long get() = endByteOffset - startByteOffset
  val isEmpty: Boolean get() = anchorByteOffset == activeByteOffset
  val isReversed: Boolean get() = anchorByteOffset > activeByteOffset
}

class ActionContext(
  val id: ActionContextId,
  val revision: ActionRevision,
  val projectId: String? = null,
  val editorSessionId: String? = null,
  val windowId: String? = null,
  currentFileUri: URI? = null,
  val languageId: String? = null,
  val document: ActionDocumentSnapshot? = null,
  val selection: ActionSelectionSnapshot? = null,
  attributes: Map<String, ActionValue> = emptyMap(),
  val semantic: ActionSemanticContext = ActionSemanticContext.Empty,
) {
  val currentFileUri: URI? = currentFileUri?.normalize()
  val attributes: Map<String, ActionValue> =
    Collections.unmodifiableMap(LinkedHashMap(attributes))

  init {
    require(projectId == null || projectId.isNotBlank())
    require(editorSessionId == null || editorSessionId.isNotBlank())
    require(windowId == null || windowId.isNotBlank())
    require(languageId == null || languageId.isNotBlank())
    require(this.attributes.keys.none(String::isBlank))

    selection?.let { selected ->
      val documentSnapshot = requireNotNull(document) {
        "An action selection must be bound to a document snapshot"
      }
      require(selected.documentId == documentSnapshot.documentId) {
        "Action selection document identity does not match its document snapshot"
      }
      require(selected.documentVersion == documentSnapshot.version) {
        "Action selection version does not match its document snapshot"
      }
      require(selected.endByteOffset <= documentSnapshot.byteLength) {
        "Action selection exceeds the document byte length"
      }
    }

    semantic[ActionSemanticSlotKey.SELECTION_RANGE]?.let { slot ->
      val range = slot as ActionSemanticSlot.SelectionRange
      val documentSnapshot = requireNotNull(document) {
        "A semantic selection range must be bound to a document snapshot"
      }
      require(range.documentId == documentSnapshot.documentId) {
        "Semantic selection range document identity does not match its document snapshot"
      }
      require(range.documentVersion == documentSnapshot.version) {
        "Semantic selection range version does not match its document snapshot"
      }
      require(range.endByteOffset <= documentSnapshot.byteLength) {
        "Semantic selection range exceeds the document byte length"
      }
    }
    semantic[ActionSemanticSlotKey.DIAGNOSTIC_ERROR]?.let { slot ->
      val diagnostic = slot as ActionSemanticSlot.DiagnosticError
      if (diagnostic.startByteOffset != null || diagnostic.endByteOffset != null) {
        val documentSnapshot = requireNotNull(document) {
          "A diagnostic range must be bound to a document snapshot"
        }
        require(
          (diagnostic.startByteOffset == null ||
            diagnostic.startByteOffset <= documentSnapshot.byteLength) &&
            (diagnostic.endByteOffset == null ||
              diagnostic.endByteOffset <= documentSnapshot.byteLength)
        ) {
          "Diagnostic range exceeds the document byte length"
        }
      }
    }
  }

  fun attribute(key: String): ActionValue? = attributes[key]

  override fun equals(other: Any?): Boolean =
    other is ActionContext && id == other.id && revision == other.revision &&
      projectId == other.projectId && editorSessionId == other.editorSessionId &&
      windowId == other.windowId && currentFileUri == other.currentFileUri &&
      languageId == other.languageId && document == other.document &&
      selection == other.selection && attributes == other.attributes && semantic == other.semantic

  override fun hashCode(): Int =
    listOf(id, revision, projectId, editorSessionId, windowId, currentFileUri,
      languageId, document, selection, attributes, semantic).hashCode()
}
