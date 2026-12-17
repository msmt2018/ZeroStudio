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

import android.content.Context
import android.view.LayoutInflater
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.view.filetree.interfaces.FileObject
import com.zerostudio.idea.view.filetree.model.Node
import androidx.core.view.isVisible
import com.blankj.utilcode.util.FileIOUtils
import com.zerostudio.idea.actions.ActionData
import com.zerostudio.idea.actions.requireFile
import com.zerostudio.idea.databinding.LayoutCreateFileJavaBinding
import com.zerostudio.idea.eventbus.events.file.FileCreationEvent
import com.zerostudio.idea.preferences.databinding.LayoutDialogTextInputBinding
import com.zerostudio.idea.projects.IProjectManager
import com.zerostudio.idea.resources.R
import com.zerostudio.idea.utils.DialogUtils
import com.zerostudio.idea.utils.ProjectWriter
import com.zerostudio.idea.utils.SingleTextWatcher
import com.zerostudio.idea.utils.flashError
import com.zerostudio.idea.utils.flashSuccess
import java.io.File
import java.util.Objects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.regex.Pattern
import jdkx.lang.model.SourceVersion
import org.greenrobot.eventbus.EventBus
import org.slf4j.LoggerFactory

/** @author android_zero */
class NewFileAction(context: Context, override val order: Int) :
    BaseDirNodeAction(
        context = context,
        labelRes = R.string.new_file,
        iconRes = R.drawable.ic_new_file,
    ) {

  override val id: String = "ide.editor.fileTree.newFile"

  companion object {
    const val RES_PATH_REGEX = "/.*/src/.*/res"
    const val LAYOUT_RES_PATH_REGEX = "/.*/src/.*/res/layout"
    const val MENU_RES_PATH_REGEX = "/.*/src/.*/res/menu"
    const val DRAWABLE_RES_PATH_REGEX = "/.*/src/.*/res/drawable"
    const val JAVA_PATH_REGEX = "/.*/src/.*/java"
    private val log = LoggerFactory.getLogger(NewFileAction::class.java)
  }

  override suspend fun execAction(data: ActionData) {
    val context = data.requireActivity()
    val file = data.requireFile()
    val node = data.getTreeNode()
    try {
      createNewFile(context, node, file, false)
    } catch (e: Exception) {
      log.error("Failed to create new file", e)
      flashError(e.cause?.message ?: e.message)
    }
  }

  private fun createNewFile(
      context: Context,
      node: Node<FileObject>?,
      file: File,
      forceUnknownType: Boolean,
  ) {
    if (forceUnknownType) {
      createNewEmptyFile(context, node, file)
      return
    }

    val projectDir = IProjectManager.getInstance().projectDirPath
    if (projectDir.isNullOrBlank()) {
      // 治本：工程未打开时走"未知类型"路径，行为等价于原 Objects.requireNonNull 抛 NPE 后的兜底
      createNewEmptyFile(context, node, file)
      return
    }
    val isJava =
        Pattern.compile(Pattern.quote(projectDir) + JAVA_PATH_REGEX)
            .matcher(file.absolutePath)
            .find()
    val isRes =
        Pattern.compile(Pattern.quote(projectDir) + RES_PATH_REGEX)
            .matcher(file.absolutePath)
            .find()
    val isLayoutRes =
        Pattern.compile(Pattern.quote(projectDir) + LAYOUT_RES_PATH_REGEX)
            .matcher(file.absolutePath)
            .find()
    val isMenuRes =
        Pattern.compile(Pattern.quote(projectDir) + MENU_RES_PATH_REGEX)
            .matcher(file.absolutePath)
            .find()
    val isDrawableRes =
        Pattern.compile(Pattern.quote(projectDir) + DRAWABLE_RES_PATH_REGEX)
            .matcher(file.absolutePath)
            .find()

    if (isJava) {
      createJavaClass(context, node, file)
      return
    }
    if (isLayoutRes && file.name == "layout") {
      createLayoutRes(context, node, file)
      return
    }
    if (isMenuRes && file.name == "menu") {
      createMenuRes(context, node, file)
      return
    }
    if (isDrawableRes && file.name == "drawable") {
      createDrawableRes(context, node, file)
      return
    }
    if (isRes && file.name == "res") {
      createNewResource(context, node, file)
      return
    }

    createNewEmptyFile(context, node, file)
  }

  private fun createJavaClass(context: Context, node: Node<FileObject>?, file: File) {
    val builder = DialogUtils.newMaterialDialogBuilder(context)
    val binding = LayoutCreateFileJavaBinding.inflate(LayoutInflater.from(context))
    binding.typeGroup.addOnButtonCheckedListener { _, _, _ ->
      binding.createLayout.isVisible = binding.typeGroup.checkedButtonId == binding.typeActivity.id
    }
    binding.name.editText?.addTextChangedListener(
        object : SingleTextWatcher() {
          override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (isValidJavaName(s)) {
              binding.name.isErrorEnabled = true
              binding.name.error = context.getString(R.string.msg_invalid_name)
            } else {
              binding.name.isErrorEnabled = false
            }
          }
        }
    )
    builder.setView(binding.root)
    builder.setTitle(R.string.new_java_class)
    builder.setPositiveButton(R.string.text_create) { dialogInterface, _ ->
      dialogInterface.dismiss()
      doCreateJavaFile(binding, file, context, node)
    }
    builder.setNegativeButton(android.R.string.cancel, null)
    builder.setCancelable(false)
    builder.create().show()
  }

  private fun doCreateJavaFile(
      binding: LayoutCreateFileJavaBinding,
      file: File,
      context: Context,
      node: Node<FileObject>?,
  ) {
    if (binding.name.isErrorEnabled) {
      flashError(R.string.msg_invalid_name)
      return
    }
    val name = binding.name.editText!!.text.toString().trim()
    if (name.isBlank()) {
      flashError(R.string.msg_invalid_name)
      return
    }

    val autoLayout =
        binding.typeGroup.checkedButtonId == binding.typeActivity.id &&
            binding.createLayout.isChecked
    val pkgName = ProjectWriter.getPackageName(file)
    if (pkgName == null || pkgName.trim().isEmpty()) {
      flashError(R.string.msg_get_package_failed)
      return
    }

    val id: Int = binding.typeGroup.checkedButtonId
    val javaName = if (name.endsWith(".java")) name else "$name.java"
    val className = if (!name.contains(".")) name else name.substring(0, name.lastIndexOf("."))
    val packagePath = pkgName.toString().replace(".", "/")
    val onCreated: () -> Unit = {
      if (autoLayout) createAutoLayout(context, file, name, packagePath)
    }
    when (id) {
      binding.typeClass.id ->
          createFile(context, node, file, javaName, ProjectWriter.createJavaClass(pkgName, className), onCreated)
      binding.typeInterface.id ->
          createFile(context, node, file, javaName, ProjectWriter.createJavaInterface(pkgName, className), onCreated)
      binding.typeEnum.id ->
          createFile(context, node, file, javaName, ProjectWriter.createJavaEnum(pkgName, className), onCreated)
      binding.typeActivity.id ->
          createFile(context, node, file, javaName, ProjectWriter.createActivity(pkgName, className), onCreated)
      else -> createFile(context, node, file, name, "", onCreated)
    }
  }

  private fun isValidJavaName(s: CharSequence?) =
      s == null || !SourceVersion.isName(s) || SourceVersion.isKeyword(s)

  private fun createLayoutRes(context: Context, node: Node<FileObject>?, file: File) =
      ensureDirectoryThenCreate(context, node, file, ProjectWriter.createLayout())

  private fun createMenuRes(context: Context, node: Node<FileObject>?, file: File) =
      ensureDirectoryThenCreate(context, node, file, ProjectWriter.createMenu())

  private fun createDrawableRes(context: Context, node: Node<FileObject>?, file: File) =
      ensureDirectoryThenCreate(context, node, file, ProjectWriter.createDrawable())

  private fun ensureDirectoryThenCreate(
      context: Context,
      node: Node<FileObject>?,
      directory: File,
      content: String,
  ) {
    val activity = context as? FragmentActivity ?: return
    activity.lifecycleScope.launch {
      val prepared = withContext(Dispatchers.IO) {
        directory.isDirectory || directory.mkdirs() || directory.isDirectory
      }
      if (!prepared) {
        flashError("Unable to create directory: ${directory.absolutePath}")
        return@launch
      }
      createNewFileWithContent(context, node, directory, content, ".xml")
    }
  }

  private fun createNewEmptyFile(context: Context, node: Node<FileObject>?, file: File) =
      createNewFileWithContent(context, node, file, "")

  private fun createAutoLayout(
      context: Context,
      directory: File,
      fileName: String,
      packagePath: String,
  ) {
    val activity = context as? FragmentActivity ?: return
    val dir = directory.toString().replace("java/$packagePath", "res/layout/")
    val layoutName = ProjectWriter.createLayoutName(fileName.replace(".java", ".xml"))
    val newFileLayout = File(dir, layoutName)
    activity.lifecycleScope.launch {
      val result = withContext(Dispatchers.IO) {
        when {
          newFileLayout.exists() -> 1
          FileIOUtils.writeFileFromString(newFileLayout, ProjectWriter.createLayout()) -> 0
          else -> -1
        }
      }
      if (result != 0) {
        flashError(
            if (result == 1) R.string.msg_layout_file_exists
            else R.string.msg_layout_file_creation_failed
        )
        return@launch
      }
      notifyFileCreated(newFileLayout, context)
    }
  }

  private fun createNewResource(context: Context, node: Node<FileObject>?, file: File) {
    val labels =
        arrayOf(
            context.getString(R.string.restype_drawable),
            context.getString(R.string.restype_layout),
            context.getString(R.string.restype_menu),
            context.getString(R.string.restype_other),
        )
    DialogUtils.newMaterialDialogBuilder(context)
        .setTitle(R.string.new_xml_resource)
        .setItems(labels) { _, position ->
          when (position) {
            0 -> createDrawableRes(context, node, File(file, "drawable"))
            1 -> createLayoutRes(context, node, File(file, "layout"))
            2 -> createMenuRes(context, node, File(file, "menu"))
            3 -> createNewFile(context, node, file, true)
          }
        }
        .create()
        .show()
  }

  private fun createNewFileWithContent(
      context: Context,
      node: Node<FileObject>?,
      file: File,
      content: String,
  ) = createNewFileWithContent(context, node, file, content, null)

  private fun createNewFileWithContent(
      context: Context,
      node: Node<FileObject>?,
      folder: File,
      content: String,
      extension: String?,
  ) {
    val binding = LayoutDialogTextInputBinding.inflate(LayoutInflater.from(context))
    val builder = DialogUtils.newMaterialDialogBuilder(context)
    binding.name.editText!!.setHint(R.string.file_name)
    builder.setTitle(R.string.new_file)
    builder.setMessage(
        context.getString(R.string.msg_can_contain_slashes) +
            "\n\n" +
            context.getString(R.string.msg_newfile_dest, folder.absolutePath)
    )
    builder.setView(binding.root)
    builder.setCancelable(false)
    builder.setPositiveButton(R.string.text_create) { dialogInterface, _ ->
      dialogInterface.dismiss()
      var name = binding.name.editText!!.text.toString().trim()
      if (name.isBlank()) {
        flashError(R.string.msg_invalid_name)
        return@setPositiveButton
      }
      if (extension != null && extension.trim().isNotEmpty()) {
        name = if (name.endsWith(extension)) name else name + extension
      }
      createFile(context, node, folder, name, content)
    }
    builder.setNegativeButton(android.R.string.cancel, null)
    builder.create().show()
  }

  private fun createFile(
      context: Context,
      node: Node<FileObject>?,
      directory: File,
      name: String,
      content: String,
      onCreated: () -> Unit = {},
  ): Boolean {
    if (name.length !in 1..40 || name.startsWith("/")) {
      flashError(R.string.msg_invalid_name)
      return false
    }
    val activity = context as? FragmentActivity ?: return false
    val newFile = File(directory, name)
    activity.lifecycleScope.launch {
      val created = withContext(Dispatchers.IO) {
        when {
          newFile.exists() -> 1
          FileIOUtils.writeFileFromString(newFile, content) -> 0
          else -> -1
        }
      }
      if (created != 0) {
        flashError(
            if (created == 1) R.string.msg_file_exists
            else R.string.msg_file_creation_failed
        )
        return@launch
      }
      notifyFileCreated(newFile, context)
      flashSuccess(R.string.msg_file_created)
      requestFileListing()
      onCreated()
    }
    return true
  }

  private fun notifyFileCreated(file: File, context: Context) {
    EventBus.getDefault().post(FileCreationEvent(file).putData(context))
  }
}
