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

package com.zerostudio.idea.handlers

import android.content.Context
import com.zerostudio.idea.lsp.api.ILanguageClient
import com.zerostudio.idea.lsp.api.ILanguageServerRegistry
import com.zerostudio.idea.lsp.java.JavaLanguageServer
import com.zerostudio.idea.lsp.kotlin.KotlinLanguageServerImpl
import com.zerostudio.idea.lsp.servers.toml.TomlServer
import com.zerostudio.idea.lsp.xml.XMLLanguageServer
import android.zero.studio.lsp.clangd.ClangdLanguageServer
/** @author Akash Yadav */
object LspHandler {

  @Suppress("UNUSED_PARAMETER")
  fun registerLanguageServers(context: Context) {
    ILanguageServerRegistry.getDefault().apply {
      getServer(JavaLanguageServer.SERVER_ID) ?: register(JavaLanguageServer())
      getServer(XMLLanguageServer.SERVER_ID) ?: register(XMLLanguageServer())
      // Kotlin LSP is started by KotlinLspIntegration once workspace/classpath are prepared.
      // Avoid eager bootstrap here to prevent duplicate processes and uninitialized sessions.
      getServer(KotlinLanguageServerImpl.SERVER_ID)
      getServer(TomlServer.SERVER_ID) ?: register(TomlServer())
      getServer(ClangdLanguageServer.SERVER_ID) ?: register(ClangdLanguageServer())
    }
  }

  fun connectClient(client: ILanguageClient) {
    ILanguageServerRegistry.getDefault().connectClient(client)
  }

  fun destroyLanguageServers(isConfigurationChange: Boolean) {
    if (isConfigurationChange) {
      return
    }
    ILanguageServerRegistry.getDefault().destroy()
  }
}
