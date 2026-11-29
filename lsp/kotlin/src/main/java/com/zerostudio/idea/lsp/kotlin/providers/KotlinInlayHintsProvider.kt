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

package com.zerostudio.idea.lsp.kotlin.providers

import com.zerostudio.idea.lsp.api.ILanguageServerRegistry
import com.zerostudio.idea.lsp.kotlin.KotlinLanguageServerImpl
import com.zerostudio.idea.lsp.models.InlayHint
import com.zerostudio.idea.lsp.models.InlayHintParams
import com.zerostudio.idea.models.Position
import com.zerostudio.idea.models.Range
import com.zerostudio.idea.progress.ICancelChecker
import com.zerostudio.idea.utils.Logger
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** @author android_zero */
class KotlinInlayHintsProvider {

  companion object {
    private val log = Logger.instance("KotlinInlayHintsProvider")
  }

  fun canProvideInlayHints(file: Path?): Boolean {
    if (file == null) return false
    val pathStr = file.toString()
    return pathStr.endsWith(".kt", true) || pathStr.endsWith(".kts", true)
  }

  fun computeInlayHints(file: Path, viewRange: Range? = null): List<InlayHint> {
    val server =
        ILanguageServerRegistry.getDefault().getServer("kotlin-lsp") as? KotlinLanguageServerImpl
    if (server == null) {
      return emptyList()
    }

    return runBlocking {
      try {
        val range = viewRange ?: Range(Position(0, 0), Position(Int.MAX_VALUE, Int.MAX_VALUE))
        val params = InlayHintParams(file, range, ICancelChecker.NOOP)

        withContext(Dispatchers.IO) { server.inlayHints(params) }
      } catch (e: Exception) {
        log.error("Failed to fetch inlay hints", e)
        emptyList()
      }
    }
  }
}
