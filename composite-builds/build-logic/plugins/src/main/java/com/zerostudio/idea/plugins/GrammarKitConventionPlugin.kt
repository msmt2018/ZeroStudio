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

package com.zerostudio.idea.plugins

import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Enables JetBrains' maintained Grammar-Kit Gradle tasks for editor language modules.
 *
 * This convention intentionally does not invent grammar package names or output paths.
 * Each language module must configure its .flex/.bnf generation tasks using its grammar
 * declarations; generated source directories should be attached to the Android source set.
 */
class GrammarKitConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    target.pluginManager.apply("org.jetbrains.intellij.platform.grammarkit")
  }
}
