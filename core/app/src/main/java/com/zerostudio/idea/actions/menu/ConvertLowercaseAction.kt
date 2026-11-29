// by android_zero

package com.zerostudio.idea.actions.menu

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.resources.R

/** 中文注释: 将选中的文本转换为小写的动作。 English annotation: Action to convert the selected text to lowercase. */
class ConvertLowercaseAction(context: Context, override val order: Int) : EditorRelatedAction() {
  override val id: String = "ide.editor.line.convert_lowercase"

  init {
    label = context.getString(R.string.convert_lowercase)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_edit_convert_lowercase)
  }

  override suspend fun execAction(data: ActionData): Boolean {
    val editor = data.getEditor() ?: return false
    val context = data.get(Context::class.java) ?: return false
    return EditorLineOperations.convertUpperLowerCase(editor, context, false)
  }
}
