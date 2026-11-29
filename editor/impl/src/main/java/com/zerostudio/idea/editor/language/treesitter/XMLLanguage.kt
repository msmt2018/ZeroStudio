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

package com.zerostudio.idea.editor.language.treesitter

import android.content.Context
import com.zerostudio.idea.editor.language.treesitter.TreeSitterLanguage.Factory
import com.zerostudio.idea.lsp.api.ILanguageServer
import com.zerostudio.idea.lsp.api.ILanguageServerRegistry
import com.zerostudio.idea.lsp.xml.XMLLanguageServer
import com.zerostudio.idea.treesitter.xml.TSLanguageXml
import io.github.rosemoe.sora.lang.Language.INTERRUPTION_LEVEL_STRONG
import io.github.rosemoe.sora.util.MyCharacter

/**
 * Tree Sitter language XML language.
 *
 * @author Akash Yadav
 */
class XMLLanguage(context: Context) :
    TreeSitterLanguage(context, lang = TSLanguageXml.getInstance(), langType = TS_TYPE) {

  override val languageServer: ILanguageServer?
    get() = ILanguageServerRegistry.getDefault().getServer(XMLLanguageServer.SERVER_ID)

  companion object {

    const val TS_TYPE = "xml"
    const val TS_TYPE_POML = "poml"
    const val TS_TYPE_UI = "ui"
    const val TS_TYPE_QRC = "qrc"
    const val TS_TYPE_SVG = "svg"
    const val TS_TYPE_KML = "kml"
    // ".xsd", ".xsl", ".xslt", ".svg", ".kml", ".pom",
    // ".plist", ".fxml", ".jnlp", ".wsdl", ".tld", ".dtml", ".rng",
    // ".rss", ".atom", ".xul", ".mxml", ".iml",".ant",".form", ".jrxml"
    @JvmField val FACTORY = Factory { XMLLanguage(it) }
  }

  override fun checkIsCompletionChar(c: Char): Boolean {
    return MyCharacter.isJavaIdentifierPart(c) || c == '<' || c == '/'
  }

  override fun getInterruptionLevel(): Int {
    return INTERRUPTION_LEVEL_STRONG
  }
}
