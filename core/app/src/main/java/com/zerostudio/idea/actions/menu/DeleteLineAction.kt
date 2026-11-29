// by android_zero
package com.zerostudio.idea.actions.menu

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.resources.R

/** 中文注释: 删除当前行或选中的行的动作。 English annotation: Action to delete the current line or selected lines. */
class DeleteLineAction(context: Context, override val order: Int) : EditorRelatedAction() {
  override val id: String = "ide.editor.line.delete"

  init {
    label = context.getString(R.string.delete_line)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_edit_delete_line)
  }

  override suspend fun execAction(data: ActionData): Boolean {
    val editor = data.getEditor() ?: return false
    val context = data.get(Context::class.java) ?: return false
    return EditorLineOperations.deleteLine(editor, context)
  }
}
