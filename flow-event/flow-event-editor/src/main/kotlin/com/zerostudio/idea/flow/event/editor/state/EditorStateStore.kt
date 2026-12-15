package com.zerostudio.idea.flow.event.editor.state
import com.zerostudio.idea.flow.event.editor.model.TextRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
/** One-instance state store. View state may conflate; committed text deltas may not. */
public class EditorStateStore(initialState: EditorInstanceState) {
 private val mutableState = MutableStateFlow(initialState)
 public val state: StateFlow<EditorInstanceState> = mutableState.asStateFlow()
 public fun updateCursor(offset: Int) { require(offset >= 0); mutate { it.copy(cursorOffset = offset) } }
 public fun updateSelection(selection: TextRange?) { mutate { it.copy(selection = selection) } }
 public fun updateViewport(firstVisibleLine: Int, visibleLineCount: Int) {
  require(firstVisibleLine >= 0 && visibleLineCount >= 0)
  mutate { it.copy(firstVisibleLine = firstVisibleLine, visibleLineCount = visibleLineCount) }
 }
 public fun setFocused(focused: Boolean) { mutate { it.copy(isFocused = focused) } }
 public fun dispose() { mutate { it.copy(isFocused = false, isDisposed = true) } }
 private fun mutate(transform: (EditorInstanceState) -> EditorInstanceState) {
  mutableState.update { current ->
   check(!current.isDisposed) { "Editor instance state is disposed" }
   transform(current)
  }
 }
}