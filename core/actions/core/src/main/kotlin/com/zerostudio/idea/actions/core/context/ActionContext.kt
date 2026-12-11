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
    init { require(value.isFinite()) { "Decimal context values must be finite" } }
  }

  class TextList private constructor(values: Collection<String>) : ActionValue {
    val values: List<String> = Collections.unmodifiableList(values.toList())
    override fun equals(other: Any?): Boolean = other is TextList && values == other.values
    override fun hashCode(): Int = values.hashCode()
    override fun toString(): String = "TextList(values=" + values + ")"

    companion object {
      fun copyOf(values: Collection<String>): TextList = TextList(values)
    }
  }
}

data class ActionSelectionSnapshot(
  val startOffset: Int,
  val endOffset: Int,
  val selectedText: String? = null,
) {
  init {
    require(startOffset >= 0)
    require(endOffset >= startOffset)
  }
  val isEmpty: Boolean get() = startOffset == endOffset
}

class ActionContext(
  val id: ActionContextId,
  val revision: ActionRevision,
  val projectId: String? = null,
  val editorSessionId: String? = null,
  val windowId: String? = null,
  currentFileUri: URI? = null,
  val languageId: String? = null,
  val selection: ActionSelectionSnapshot? = null,
  attributes: Map<String, ActionValue> = emptyMap(),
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
  }

  fun attribute(key: String): ActionValue? = attributes[key]

  override fun equals(other: Any?): Boolean =
    other is ActionContext && id == other.id && revision == other.revision &&
      projectId == other.projectId && editorSessionId == other.editorSessionId &&
      windowId == other.windowId && currentFileUri == other.currentFileUri &&
      languageId == other.languageId && selection == other.selection &&
      attributes == other.attributes

  override fun hashCode(): Int =
    listOf(id, revision, projectId, editorSessionId, windowId, currentFileUri,
      languageId, selection, attributes).hashCode()
}
