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

package com.zerostudio.idea.lsp.kotlin.utils

import com.zerostudio.idea.lsp.api.ILanguageServerRegistry
import com.zerostudio.idea.lsp.kotlin.KotlinLanguageServerImpl
import com.zerostudio.idea.utils.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** @author android_zero */
object KlsUriDecoder {
  private val log = Logger.instance("KlsUriDecoder")

  fun isKlsUri(uriStr: String): Boolean {
    return uriStr.startsWith("kls:", ignoreCase = true)
  }

  fun fetchClassContents(uriStr: String): String? {
    val server =
        ILanguageServerRegistry.getDefault().getServer("kotlin-lsp") as? KotlinLanguageServerImpl
    if (server == null) {
      log.warn("LSP server missing, cannot fetch kls content: $uriStr")
      return null
    }

    return runBlocking {
      withContext(Dispatchers.IO) {
        try {
          val req = mapOf("textDocument" to mapOf("uri" to uriStr))
          val res = server.executeWorkspaceCommand("kotlin/jarClassContents", listOf(req))

          if (res != null && res.isJsonPrimitive) {
            res.asString
          } else {
            null
          }
        } catch (e: Exception) {
          log.error("Failed to decode KLS URI", e)
          null
        }
      }
    }
  }

  fun createTempReadOnlyFileForKls(uriStr: String): java.io.File? {
    val content = fetchClassContents(uriStr) ?: return null

    return try {
      val fileName = uriStr.substringAfterLast('/').substringBefore('?')
      val ext = if (fileName.endsWith(".class")) ".java" else ".kt"
      val nameOnly = fileName.substringBeforeLast('.')

      val tmpDir = com.zerostudio.idea.utils.Environment.TMP_DIR
      val tmpFile = java.io.File(tmpDir, "KlsDecompiled_$nameOnly$ext")

      tmpFile.writeText(
          "/* \n * Decompiled by AndroidIDE Kotlin LSP \n * Source: $uriStr \n */\n\n$content"
      )
      tmpFile.setReadOnly()

      tmpFile
    } catch (e: Exception) {
      log.error("Failed to create temp decompiled file", e)
      null
    }
  }
}
