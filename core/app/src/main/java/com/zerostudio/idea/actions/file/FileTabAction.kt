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

import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.ActionItem.Location
import com.zerostudio.idea.actions.ActionItem.Location.EDITOR_FILE_TABS
import com.zerostudio.idea.actions.EditorActivityAction
import com.zerostudio.idea.actions.markInvisible
import com.zerostudio.idea.activities.editor.EditorHandlerActivity

/**
 * Action related to file tabs. Shown only when there is at least one file opened.
 *
 * @author Akash Yadav
 */
abstract class FileTabAction : EditorActivityAction() {

  override var location: Location = EDITOR_FILE_TABS
  override var requiresUIThread: Boolean = true

  override fun prepare(data: ActionData) {
    super.prepare(data)

    if (!visible) {
      return
    }

    val activity =
        data.getActivity()
            ?: run {
              markInvisible()
              return
            }

    // Previously the close-tab menu items were hidden whenever no editor files
    // were open, which made them unusable as soon as the user only had
    // fragment-backed tabs (Markdown preview, etc.) open. The close / close-others
    // / close-all actions now also understand fragment tabs, so keep the menu
    // items visible whenever ANY tab is open.
    visible = activity.hasOpenTabs()
    enabled = visible
  }

  override suspend fun execAction(data: ActionData): Any {
    val activity = data.getActivity() ?: return false
    return activity.doAction(data)
  }

  abstract fun EditorHandlerActivity.doAction(data: ActionData): Boolean
}
