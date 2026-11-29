// by android_zero
package com.zerostudio.idea.actions.menu

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.resources.R

/**
 * 中文注释: 减少当前行或选中区域缩进的动作。 English annotation: Action to decrease the indentation of the current line
 * or selected region.
 */
class DecreaseIndentAction(context: Context, override val order: Int) : EditorRelatedAction() {
  override val id: String = "ide.editor.line.decrease_indent"

  init {
    label = context.getString(R.string.decrease_indent)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_edit_decrease_indent)
  }

  override suspend fun execAction(data: ActionData): Boolean {
    val editor = data.getEditor() ?: return false
    val context = data.get(Context::class.java) ?: return false
    return EditorLineOperations.decreaseIndent(editor, context)
  }
}
