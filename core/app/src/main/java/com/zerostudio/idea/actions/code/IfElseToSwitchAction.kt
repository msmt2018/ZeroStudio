package com.zerostudio.idea.actions.code

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.actions.menu.*
import com.zerostudio.idea.editor.ui.IDEEditor
import com.zerostudio.idea.resources.R

class IfElseToSwitchAction(context: Context, override val order: Int) : EditorRelatedAction() {
  override val id: String = "ide.editor.refactor.if_to_switch"

  init {
    label = "If/Else2Switch/When"
    icon =
        ContextCompat.getDrawable(
            context,
            com.zerostudio.idea.R.drawable.ic_edit_refactor_if_to_switch,
        )
  }

  override fun prepare(data: ActionData) {
    super.prepare(data)
    if (!visible) return

    val editor = data.get(IDEEditor::class.java)
    enabled = editor != null && EditorLineOperations.isCursorInConvertibleIfElse(editor)
  }

  override suspend fun execAction(data: ActionData): Boolean {
    val editor = data.get(IDEEditor::class.java) ?: return false
    return EditorLineOperations.convertIfElseToSwitch(editor)
  }
}
