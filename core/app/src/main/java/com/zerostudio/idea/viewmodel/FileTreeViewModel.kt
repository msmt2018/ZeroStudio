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

package com.zerostudio.idea.viewmodel

import com.zerostudio.idea.view.filetree.widget.FileTree
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.zerostudio.idea.tasks.executeAsync
import com.zerostudio.idea.tasks.runOnUiThread

/**
 * [ViewModel] for the file tree fragment.
 *
 * @author android_zero
 */
class FileTreeViewModel : ViewModel() {

  val treeState = MutableLiveData<String>(null)

  val savedState: String
    get() = treeState.value ?: ""

  fun saveState(treeView: FileTree?) {
    treeView?.let { tree ->
      executeAsync({
        // Extract expanded paths from the new FileTree architecture
        return@executeAsync tree.getSaveState()
      }) { result ->
        runOnUiThread { treeState.value = result }
      }
    }
  }
}
