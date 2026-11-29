package com.zerostudio.idea.layouteditor.adapters.models

import android.graphics.drawable.Drawable
import com.zerostudio.idea.layouteditor.utils.FileUtil

data class DrawableFile(var versions: Int, var drawable: Drawable, var path: String) {
  var name: String = FileUtil.getLastSegmentFromPath(path)
}
