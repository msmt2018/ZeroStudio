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

package com.zerostudio.idea.templates.base.util

/** Minimal XML writer for project-template generation. */
open class XmlBuilder {
  protected val xml = StringBuilder()

  open fun startElement(name: String, close: Boolean = false): XmlBuilder {
    xml.append('<').append(name)
    if (close) closeStartElement()
    return this
  }

  open fun endElement(name: String): XmlBuilder {
    xml.append("</").append(name).append('>')
    return this
  }

  open fun closeStartElement(): XmlBuilder {
    xml.append('>')
    return this
  }

  open fun selfCloseElement(): XmlBuilder {
    xml.append("/>")
    return this
  }

  open fun addSingleAttribute(name: String, value: String): XmlBuilder {
    xml.append(' ')
      .append(name)
      .append("=\"")
      .append(value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;"))
      .append('"')
    return this
  }

  open fun androidAttribute(name: String, value: String): XmlBuilder =
    addSingleAttribute("android:$name", value)

  open fun append(value: String): XmlBuilder {
    xml.append(value)
    return this
  }

  open fun append(value: Char): XmlBuilder {
    xml.append(value)
    return this
  }

  open fun linefeed(): XmlBuilder {
    xml.append('\n')
    return this
  }

  open fun indent(level: Int): XmlBuilder {
    repeat(level.coerceAtLeast(0)) { xml.append("  ") }
    return this
  }

  override fun toString(): String = xml.toString()
}

/** XML writer that optionally formats nested elements on separate indented lines. */
class IndentedXmlBuilder(private val autoIndent: Boolean = false) : XmlBuilder() {
  private var indentLevel = 0

  override fun startElement(name: String, close: Boolean): XmlBuilder {
    if (autoIndent && xml.isNotEmpty()) {
      linefeed()
      indent(indentLevel)
    }
    super.startElement(name, close)
    indentLevel++
    return this
  }

  override fun endElement(name: String): XmlBuilder {
    indentLevel = (indentLevel - 1).coerceAtLeast(0)
    if (autoIndent) {
      linefeed()
      indent(indentLevel)
    }
    return super.endElement(name)
  }

  override fun selfCloseElement(): XmlBuilder {
    indentLevel = (indentLevel - 1).coerceAtLeast(0)
    return super.selfCloseElement()
  }

  override fun addSingleAttribute(name: String, value: String): XmlBuilder {
    if (autoIndent) {
      linefeed()
      indent(indentLevel)
    }
    return super.addSingleAttribute(name, value)
  }
}

typealias IndentedXmlConfigurator = XmlBuilder.() -> Unit

/** Creates an element, configures it, and closes it. */
inline fun XmlBuilder.createElement(
  name: String,
  closeStartTag: Boolean = false,
  selfClose: Boolean = false,
  crossinline configure: XmlBuilder.() -> Unit,
) {
  startElement(name, closeStartTag)
  configure()
  if (selfClose) selfCloseElement() else endElement(name)
}

/** Adds a string resource entry. */
fun XmlBuilder.stringRes(name: String, value: String, indent: Boolean = true) {
  if (indent) indent(1)
  createElement("string") {
    addSingleAttribute("name", name)
    closeStartElement()
    append(value)
  }
  linefeed()
}

/** Returns XML with a declaration prepended. */
fun XmlBuilder.withXmlDecl(): String = toString().withXmlDecl()

/** Prepends an XML declaration. */
fun String.withXmlDecl(): String = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n$this"
