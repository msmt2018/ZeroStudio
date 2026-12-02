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

package com.zerostudio.idea.tooling.api.util

import com.android.builder.model.v2.ide.LibraryType.ANDROID_LIBRARY
import com.zerostudio.idea.builder.model.DefaultLibrary
import com.zerostudio.idea.builder.model.UNKNOWN_PACKAGE
import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Find the package name for this library. If this library is not an [ANDROID_LIBRARY] or if error
 * occurs while extracting the package name, [UNKNOWN_PACKAGE] is returned.
 */
fun DefaultLibrary.findPackageName(): String {
  if (!lookupPackage) {
    return this.packageName
  }

  if (type != ANDROID_LIBRARY) {
    this.lookupPackage = false
    return UNKNOWN_PACKAGE
  }

  val manifestFile = androidLibraryData!!.manifest
  if (!manifestFile.exists()) {
    this.lookupPackage = false
    return UNKNOWN_PACKAGE
  }

  this.lookupPackage = false
  this.packageName = extractPackageName(manifestFile) ?: UNKNOWN_PACKAGE
  return this.packageName
}

/** Extracts the package name from an Android manifest without resolving external entities. */
fun extractPackageName(manifestFile: File): String? {
  return runCatching {
    val factory = DocumentBuilderFactory.newInstance().apply {
      isNamespaceAware = true
      isXIncludeAware = false
      isExpandEntityReferences = false
      setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
      setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
      setFeature("http://xml.org/sax/features/external-general-entities", false)
      setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    }
    val root = factory.newDocumentBuilder().parse(manifestFile).documentElement
    if (root == null || root.tagName != "manifest") null
    else root.getAttribute("package").takeIf(String::isNotBlank)
  }.getOrNull()
}
