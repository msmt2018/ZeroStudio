package com.zerostudio.idea.provider

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import com.zerostudio.idea.view.filetree.interfaces.FileIconProvider
import com.zerostudio.idea.view.filetree.interfaces.FileObject
import com.zerostudio.idea.view.filetree.model.Node
import com.zerostudio.idea.view.filetree.provider.file
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.zerostudio.idea.R
import com.zerostudio.idea.models.FileExtension
import java.io.File

/**
 * 文件图标提供器。
 *
 * @author android_zero
 */
class IDEFileIconProvider(private val context: Context) : FileIconProvider {
  private val navigationIconTint: Int
    get() {
      val nightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
      return if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
        0xFFFFFFFF.toInt()
      } else {
        0xFF1F2937.toInt()
      }
    }

  private fun getTintedNavigationIcon(resId: Int): Drawable? {
    return ContextCompat.getDrawable(context, resId)?.mutate()?.also { drawable ->
      DrawableCompat.setTint(drawable, navigationIconTint)
    }
  }

  override fun getIcon(node: Node<FileObject>): Drawable? {
    val fileObj =
        extractNativeFile(node.value)
            ?: return ContextCompat.getDrawable(context, R.drawable.ic_file_type_unknown)

    val iconRes =
        if (node.value.isDirectory()) {
          FileExtension.Factory.forDirectoryName(node.value.getName()).icon
        } else {
          FileExtension.Factory.forFile(fileObj).icon
        }
    return ContextCompat.getDrawable(context, iconRes)
  }

  override fun getChevronRight(): Drawable? = getTintedNavigationIcon(R.drawable.ic_chevron_right)

  override fun getExpandMore(): Drawable? = getTintedNavigationIcon(R.drawable.ic_chevron_down)

  companion object {
    fun extractNativeFile(fileObj: FileObject): File? {
      // 支持 com.zerostudio.idea.view.filetree 的原生 file 以及 DataTree 里的自定义虚拟类
      if (fileObj is file) return fileObj.getNativeFile()
      if (fileObj is File) return fileObj
      // 通过反射或路径降级提取
      return File(fileObj.getAbsolutePath())
    }
  }
}
