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

import com.zerostudio.idea.lsp.api.AbstractServiceProvider
import com.zerostudio.idea.lsp.api.ICompletionProvider
import com.zerostudio.idea.lsp.api.ILanguageServerRegistry
import com.zerostudio.idea.lsp.kotlin.KotlinLanguageServerImpl
import com.zerostudio.idea.lsp.models.CompletionParams
import com.zerostudio.idea.lsp.models.CompletionResult
import com.zerostudio.idea.utils.Logger

/** @author android_zero */
class KotlinCompletionProvider : AbstractServiceProvider(), ICompletionProvider {

  companion object {
    private val log = Logger.instance("KotlinCompletionProvider")
  }

  override fun canComplete(file: java.nio.file.Path?): Boolean {
    if (file == null) return false
    val pathStr = file.toString()
    return super.canComplete(file) &&
        (pathStr.endsWith(".kt", true) || pathStr.endsWith(".kts", true))
  }

  override fun complete(params: CompletionParams): CompletionResult {
    abortCompletionIfCancelled()

    if (!settings.completionsEnabled()) {
      return CompletionResult.EMPTY
    }

    try {
      val server =
          ILanguageServerRegistry.getDefault().getServer("kotlin-lsp") as? KotlinLanguageServerImpl
              ?: return CompletionResult.EMPTY

      // 直接返回 Kotlin LSP + 增强转换后的原始结果，不在 Provider 层做二次过滤，
      // 避免屏蔽来源候选项（例如 import/FQN 相关提示）。
      return server.complete(params)
    } catch (e: Exception) {
      log.error("Exception occurred during Kotlin completion resolution", e)
      return CompletionResult.EMPTY
    }
  }
}
