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

package com.zerostudio.idea.actions.sidebar

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.zerostudio.idea.R
import com.zerostudio.idea.fragments.git.GitProjectsFragment
import kotlin.reflect.KClass

/**
 * Sidebar action for showing the file tree (项目文件树).
 *
 * 注: fragmentClass 指向 [GitProjectsFragment] — IDE 文件树核心 fragment,
 * 位于 `fragments/git/`，保留项目文件树管理及文件树操作。
 * Git 专用管理页面已移除；项目文件树不再提供独立的 Git UI 导航入口。
 * [com.zerostudio.idea.fragments.sidebar.FileTreeFragment] 为旧备用实现。
 *
 * @author Akash Yadav
 */
class FileTreeSidebarAction(context: Context, override val order: Int) : AbstractSidebarAction() {

  companion object {
    const val ID = "ide.editor.sidebar.fileTree"
  }

  override val id: String = ID
  override val fragmentClass: KClass<out Fragment> = GitProjectsFragment::class

  init {
    icon = null
    // label = context.getString(R.string.msg_file_tree)
    icon = ContextCompat.getDrawable(context, R.drawable.ic_folder)
  }
}
