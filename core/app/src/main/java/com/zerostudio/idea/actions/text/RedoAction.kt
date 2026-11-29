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

package com.zerostudio.idea.actions.text

import android.content.Context
import android.view.MenuItem
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.EditorRelatedAction
import com.zerostudio.idea.actions.markInvisible
import com.zerostudio.idea.resources.R

/** @author Akash Yadav */
class RedoAction(context: Context, override val order: Int) : EditorRelatedAction() {

  init {
    label = context.getString(R.string.redo)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_redo)
  }

  override val id: String = "ide.editor.code.text.redo"

  override fun prepare(data: ActionData) {
    super.prepare(data)

    if (!visible) {
      return
    }

    val editor =
        data.getEditor()
            ?: run {
              markInvisible()
              return
            }

    enabled = editor.canRedo()
  }

  override suspend fun execAction(data: ActionData): Boolean {
    val editor =
        data.getEditor()
            ?: run {
              markInvisible()
              return false
            }

    editor.redo()
    data.getActivity()?.invalidateOptionsMenu()
    return true
  }

  /**
   * Always show this action in the editor toolbar, similar to other fixed toolbar entries like
   * [com.zerostudio.idea.actions.build.QuickRunWithCancellationAction] and
   * [com.zerostudio.idea.actions.build.RunTasksAction].
   */
  override fun getShowAsActionFlags(data: ActionData): Int = MenuItem.SHOW_AS_ACTION_ALWAYS
}
