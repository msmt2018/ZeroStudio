/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.zerostudio.idea.actions.editor

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.ActionItem
import com.zerostudio.idea.actions.ActionStyle
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.actions.menu.EditorLineOperations
import com.zerostudio.idea.resources.R

/**
 * Expands the current selection using the language server set in editor.
 *
 * @author Akash Yadav
 */
class ExpandSelectionAction(context: Context, override val order: Int) : EditorRelatedAction() {
  override val id: String = "ide.editor.code.actions.expandSelection"
  override var location: ActionItem.Location = ActionItem.Location.EDITOR_TEXT_ACTIONS

  init {
    label = context.getString(R.string.action_expand_selection)

    icon = ContextCompat.getDrawable(context, R.drawable.ic_expand_selection)

    style = ActionStyle(textSizeSp = 10f, paddingHorizontalDp = 2)
  }

  override suspend fun execAction(data: ActionData): Any {
    val editor = data.getEditor() ?: return false
    return EditorLineOperations.expandSelection(editor)
  }
}
