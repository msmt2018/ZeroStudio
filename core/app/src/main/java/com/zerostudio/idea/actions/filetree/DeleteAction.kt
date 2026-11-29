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

package com.zerostudio.idea.actions.filetree

import android.app.ProgressDialog
import android.content.Context
import com.blankj.utilcode.util.FileUtils
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.requireFile
import com.zerostudio.idea.eventbus.events.file.FileDeletionEvent
import com.zerostudio.idea.projects.FileManager
import com.zerostudio.idea.resources.R
import com.zerostudio.idea.tasks.executeAsync
import com.zerostudio.idea.utils.DialogUtils
import com.zerostudio.idea.utils.FlashType
import com.zerostudio.idea.utils.flashMessage
import java.io.File
import org.greenrobot.eventbus.EventBus

/**
 * File tree action to delete files.
 *
 * @author android_zero
 */
class DeleteAction(context: Context, override val order: Int) :
    BaseFileTreeAction(context, labelRes = R.string.delete_file, iconRes = R.drawable.ic_delete) {

  override val id: String = "ide.editor.fileTree.delete"

  override suspend fun execAction(data: ActionData) {
    val context = data.requireActivity()
    val file = data.requireFile()
    val lastHeld = data.getTreeNode() // 现在的类型是 Node<FileObject>
    val builder = DialogUtils.newMaterialDialogBuilder(context)
    builder
        .setNegativeButton(R.string.no, null)
        .setPositiveButton(R.string.yes) { dialogInterface, _ ->
          dialogInterface.dismiss()
          val progressDialog =
              ProgressDialog.show(
                  context,
                  null,
                  context.getString(R.string.please_wait),
                  true,
                  false,
              )
          executeAsync({ FileUtils.delete(file) }) { deleted ->
            progressDialog.dismiss()
            flashMessage(
                if (deleted == true) R.string.deleted else R.string.delete_failed,
                if (deleted == true) FlashType.SUCCESS else FlashType.ERROR,
            )

            if (deleted == true) {
              notifyFileDeleted(file, context)
              requestFileListing()

              val frag = context.getEditorForFile(file)
              if (frag != null) {
                context.closeFile(context.findIndexOfEditorByFile(frag.file))
              }
            }
          }
        }
        .setTitle(R.string.title_confirm_delete)
        .setMessage(
            context.getString(
                R.string.msg_confirm_delete,
                String.format("%s [%s]", file.name, file.absolutePath),
            )
        )
        .setCancelable(false)
        .create()
        .show()
  }

  private fun notifyFileDeleted(file: File, context: Context) {
    val deletionEvent = FileDeletionEvent(file)
    FileManager.onFileDeleted(deletionEvent)
    EventBus.getDefault().post(deletionEvent.putData(context))
  }
}
