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

package com.zerostudio.idea.actions.build

import android.content.Context
import androidx.core.content.ContextCompat
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.BaseBuildAction
import com.zerostudio.idea.activities.editor.EditorHandlerActivity
import com.zerostudio.idea.fragments.RunTasksDialogFragment
import com.zerostudio.idea.preferences.internal.EditorPreferences
import com.zerostudio.idea.resources.R

/**
 * @author Akash Yadav
 * @author android_zero
 */
class RunTasksAction(context: Context, override val order: Int) : BaseBuildAction() {
  override val id: String = "ide.editor.build.runTasks"
  private var dialog: RunTasksDialogFragment? = null

  init {
    label = context.getString(R.string.title_run_tasks)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_run_tasks)
  }

  /**
   * Executes the action to show the run tasks dialog.
   *
   * @param data The context data for the action.
   * @return The [RunTasksDialogFragment] instance to be shown.
   * @see com.zerostudio.idea.actions.ActionItem.execAction
   * @see IEditorHandler.saveAll
   */
  override suspend fun execAction(data: ActionData): Any {
    if (EditorPreferences.autoSaveBeforeBuild) {
      val activity = data.getActivity() as? EditorHandlerActivity
      activity?.saveAll(notify = false, requestSync = false)
    }
    dialog?.dismiss()
    dialog = null
    dialog = RunTasksDialogFragment()
    return dialog!!
  }

  override fun postExec(data: ActionData, result: Any) {
    if (result !is RunTasksDialogFragment) {
      return
    }

    val activity = data.getActivity() ?: return
    result.show(activity.supportFragmentManager, this.id)
  }

  override fun destroy() {
    super.destroy()
    try {
      dialog?.dismiss()
    } catch (e: Exception) {
      // ignored
    }
    dialog = null
  }
}
