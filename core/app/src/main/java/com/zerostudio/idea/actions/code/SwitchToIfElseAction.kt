package com.zerostudio.idea.actions.code

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.actions.menu.*
import com.zerostudio.idea.editor.ui.IDEEditor
import com.zerostudio.idea.resources.R

class SwitchToIfElseAction(context: Context, override val order: Int) : EditorRelatedAction() {
  override val id: String = "ide.editor.refactor.switch_to_if"

  init {
    label = "Switch/When2If/Else"
    icon =
        ContextCompat.getDrawable(
            context,
            com.zerostudio.idea.R.drawable.ic_edit_refactor_switch_to_if,
        )
  }

  override fun prepare(data: ActionData) {
    super.prepare(data)
    if (!visible) return

    val editor = data.get(IDEEditor::class.java)
    // enabled = editor != null && EditorLineOperations.isCursorInSwitch(editor)
  }

  override suspend fun execAction(data: ActionData): Boolean {
    val editor = data.get(IDEEditor::class.java) ?: return false
    return EditorLineOperations.convertSwitchToIfElse(editor)
  }
}
