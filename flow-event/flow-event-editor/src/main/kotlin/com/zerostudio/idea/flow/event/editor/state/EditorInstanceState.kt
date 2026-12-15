package com.zerostudio.idea.flow.event.editor.state
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.model.TextRange
public data class EditorInstanceState(
 public val editorInstanceId: EditorInstanceId, public val documentId: DocumentId,
 public val cursorOffset: Int = 0, public val selection: TextRange? = null,
 public val firstVisibleLine: Int = 0, public val visibleLineCount: Int = 0,
 public val isFocused: Boolean = false, public val isDisposed: Boolean = false,
) {
 init {
  require(cursorOffset >= 0); require(firstVisibleLine >= 0 && visibleLineCount >= 0)
  require(!isDisposed || !isFocused) { "Disposed editor instances cannot remain focused" }
 }
}