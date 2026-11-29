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

package com.zerostudio.idea.actions.file

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.R
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.activities.editor.EditorHandlerActivity

/**
 * Closes all opened files except the selected one.
 *
 * @author Akash Yadav
 */
class CloseOtherFilesAction(context: Context, override val order: Int) : FileTabAction() {

  override val id: String = "ide.editor.fileTab.close.others"

  init {
    label = context.getString(R.string.action_closeOthers)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_close_others)
  }

  override fun EditorHandlerActivity.doAction(data: ActionData): Boolean {
    // closeOthers() only iterates editor file indices and silently ignores fragment
    // tabs in the same TabLayout. closeOtherTabs() walks the TabLayout itself so
    // that both kinds of tabs are closed correctly.
    val tabIndex = content.tabs.selectedTabPosition
    if (tabIndex < 0) return true
    closeOtherTabs(tabIndex)
    invalidateOptionsMenu()
    return true
  }
}
