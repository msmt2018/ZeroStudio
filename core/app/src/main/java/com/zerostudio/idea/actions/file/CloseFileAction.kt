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
 * Closes the current file.
 *
 * @author Akash Yadav
 */
class CloseFileAction(context: Context, override val order: Int) : FileTabAction() {

  override val id: String = "ide.editor.fileTab.close.current"

  init {
    label = context.getString(R.string.action_closeThis)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_close_this)
  }

  override fun EditorHandlerActivity.doAction(data: ActionData): Boolean {
    // Use the tab-aware close entry point so that fragment-backed tabs
    // (e.g. MarkdownPreviewFragment) hosted in the same TabLayout as editor file
    // tabs can be closed too. closeFile(int) treats the index as a file index in
    // the EditorViewModel, which is incorrect for fragment tabs.
    val tabIndex = content.tabs.selectedTabPosition
    if (tabIndex < 0) return true
    closeTabAt(tabIndex) { invalidateOptionsMenu() }
    return true
  }
}
