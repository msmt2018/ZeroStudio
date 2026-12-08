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

import com.android.build.gradle.LibraryExtension
import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Configures Grammar-Kit generation for Android language library modules.
 *
 * Grammar sources live in src/main/grammarkit. The upstream plugin exposes one
 * generateLexer and one generateParser task, so this convention supports one
 * .flex and one .bnf file per module. Output directories remain under build/.
 */
class GrammarKitConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) = with(target) {
    pluginManager.apply("org.jetbrains.intellij.platform.grammarkit")

    val grammarDirectory = layout.projectDirectory.dir("src/main/grammarkit").asFile
    val flexFiles = grammarDirectory.walkTopDown().filter { it.isFile && it.extension == "flex" }.toList()
    val bnfFiles = grammarDirectory.walkTopDown().filter { it.isFile && it.extension == "bnf" }.toList()

    if (flexFiles.size > 1 || bnfFiles.size > 1) {
      throw GradleException(
        "Grammar-Kit convention supports one .flex and one .bnf per module; found " +
          "${flexFiles.size} flex and ${bnfFiles.size} bnf files in $grammarDirectory. " +
          "Split grammars into separate modules or configure task instances explicitly."
      )
    }

    val generatedLexer = layout.buildDirectory.dir("generated/sources/grammarkit/lexer/java/main")
    val generatedParser = layout.buildDirectory.dir("generated/sources/grammarkit/parser/java/main")

    if (flexFiles.isNotEmpty()) {
      val source = flexFiles.single()
      tasks.named("generateLexer").configure {
        setPropertyValue("sourceFile", source.absolutePath)
        setPropertyValue("targetOutputDir", generatedLexer.get().asFile.absolutePath)
        setPropertyValue("purgeOldFiles", true)
      }
    }

    if (bnfFiles.isNotEmpty()) {
      val source = bnfFiles.single()
      val parserClass = extractAttribute(source, "parserClass")
        ?: throw GradleException("Missing parserClass attribute in Grammar-Kit file: $source")
      val psiPackage = extractAttribute(source, "psiPackage")
        ?: throw GradleException("Missing psiPackage attribute in Grammar-Kit file: $source")
      val parserPackage = parserClass.substringBeforeLast('.', "")
      val parserPath = parserClass.substringAfterLast('.').plus(".java")
      val parserRelativePath =
        if (parserPackage.isEmpty()) parserPath else parserPackage.replace('.', '/') + "/" + parserPath

      tasks.named("generateParser").configure {
        setPropertyValue("sourceFile", source.absolutePath)
        setPropertyValue("targetRootOutputDir", generatedParser.get().asFile.absolutePath)
        setPropertyValue("pathToParser", parserRelativePath)
        setPropertyValue("pathToPsiRoot", psiPackage.replace('.', '/'))
        setPropertyValue("purgeOldFiles", true)
      }
    }

    pluginManager.withPlugin("com.android.library") {
      extensions.configure(LibraryExtension::class.java) {
        sourceSets.getByName("main").java.srcDir(generatedLexer)
        sourceSets.getByName("main").java.srcDir(generatedParser)
      }

      tasks.configureEach {
        if (name.startsWith("compile") && (name.endsWith("JavaWithJavac") || name.contains("Kotlin"))) {
          if (flexFiles.isNotEmpty()) dependsOn("generateLexer")
          if (bnfFiles.isNotEmpty()) dependsOn("generateParser")
        }
      }
    }
  }

  private fun extractAttribute(grammar: File, attribute: String): String? {
    val pattern = Regex("""(?:^|[\\s{])$attribute\\s*=\\s*["']([^"']+)["']""")
    return pattern.find(grammar.readText())?.groupValues?.get(1)
  }

  /** Sets a Gradle Property via its task getter without depending on plugin task classes. */
  private fun Any.setPropertyValue(name: String, value: Any) {
    val getter = javaClass.methods.firstOrNull {
      it.name == "get" + name.replaceFirstChar(Char::uppercase) && it.parameterCount == 0
    } ?: throw GradleException("Grammar-Kit task does not expose property '$name': ${javaClass.name}")
    val property = getter.invoke(this)
    val setMethod = property.javaClass.methods.firstOrNull {
      it.name == "set" && it.parameterCount == 1
    } ?: throw GradleException("Grammar-Kit property '$name' is not writable")
    setMethod.invoke(property, value)
  }
}
