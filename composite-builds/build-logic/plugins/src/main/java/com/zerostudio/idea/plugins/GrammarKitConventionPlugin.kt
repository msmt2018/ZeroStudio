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
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider

/**
 * Configures build-time Grammar-Kit generation for Android language libraries.
 *
 * Grammar sources are discovered below src/main/grammarkit. The upstream plugin
 * exposes one lexer and one parser task, so this convention accepts at most one
 * .flex and one .bnf file per module. Generated Java is kept below build/.
 *
 * Grammar-Kit is a generator only: this plugin does not add IntelliJ runtime
 * dependencies to Android modules.
 */
class GrammarKitConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) = with(target) {
    pluginManager.apply("org.jetbrains.intellij.platform.grammarkit")

    val grammarDirectory = layout.projectDirectory.dir("src/main/grammarkit").asFile
    val flexFiles = findGrammarFiles(grammarDirectory, "flex")
    val bnfFiles = findGrammarFiles(grammarDirectory, "bnf")

    validateGrammarCount(grammarDirectory, flexFiles, bnfFiles)

    val generatedLexer = layout.buildDirectory.dir("generated/sources/grammarkit/lexer/java/main")
    val generatedParser = layout.buildDirectory.dir("generated/sources/grammarkit/parser/java/main")

    val lexerTask: TaskProvider<out Task>? =
      flexFiles.singleOrNull()?.let { source ->
        tasks.named("generateLexer").also { task ->
          task.configure {
            setTaskProperty("sourceFile", source)
            setTaskProperty("targetOutputDir", generatedLexer.get().asFile)
            setTaskProperty("purgeOldFiles", true)
          }
        }
      }

    val parserTask: TaskProvider<out Task>? =
      bnfFiles.singleOrNull()?.let { source ->
        configureParserTask(source, generatedParser.get().asFile)
      }

    pluginManager.withPlugin("com.android.library") {
      extensions.configure(LibraryExtension::class.java) {
        val mainJava = sourceSets.getByName("main").java
        // Task providers carry their output metadata, allowing Gradle to infer
        // generation-before-compilation dependencies without task-name guessing.
        lexerTask?.let(mainJava::srcDir)
        parserTask?.let(mainJava::srcDir)
      }
    }
  }

  private fun Project.findGrammarFiles(directory: File, extension: String): List<File> {
    if (!directory.exists()) return emptyList()
    return directory.walkTopDown()
      .filter { it.isFile && it.extension.equals(extension, ignoreCase = true) }
      .sortedBy { it.relativeTo(directory).invariantSeparatorsPath }
      .toList()
  }

  private fun Project.validateGrammarCount(
    directory: File,
    flexFiles: List<File>,
    bnfFiles: List<File>
  ) {
    if (flexFiles.size > 1 || bnfFiles.size > 1) {
      throw GradleException(
        "Grammar-Kit convention supports at most one .flex and one .bnf file per module. " +
          "Found ${flexFiles.size} .flex and ${bnfFiles.size} .bnf files under " +
          "${directory.relativeTo(projectDir)}. Split grammars into separate modules or " +
          "register additional Grammar-Kit task instances explicitly."
      )
    }
  }

  private fun Project.configureParserTask(source: File, outputDirectory: File): TaskProvider<out Task> {
    val parserClass = extractAttribute(source, "parserClass")
      ?: throw GradleException("Missing parserClass attribute in Grammar-Kit file: $source")
    val generatePsi = isPsiGenerationEnabled(source)
    val psiPackage = extractAttribute(source, "psiPackage")

    if (generatePsi && psiPackage.isNullOrBlank()) {
      throw GradleException(
        "Grammar-Kit file $source generates PSI but does not declare psiPackage. " +
          "Declare psiPackage or disable PSI generation when PSI is implemented manually."
      )
    }

    val parserTask = tasks.named("generateParser")
    parserTask.configure {
      setTaskProperty("sourceFile", source)
      setTaskProperty("targetRootOutputDir", outputDirectory)
      setTaskProperty("purgeOldFiles", true)

      // Grammar-Kit's custom parser and PSI paths are a pair. For grammars that
      // disable PSI generation, leave both unset and use the parser output root.
      if (generatePsi) {
        val parserPackage = parserClass.substringBeforeLast('.', "")
        val parserFile = parserClass.substringAfterLast('.') + ".java"
        val parserRelativePath =
          if (parserPackage.isBlank()) parserFile
          else parserPackage.replace('.', '/') + "/" + parserFile

        setTaskProperty("pathToParser", parserRelativePath)
        setTaskProperty("pathToPsiRoot", psiPackage!!.replace('.', '/'))
      }
    }
    return parserTask
  }

  private fun extractAttribute(grammar: File, attribute: String): String? {
    val pattern = Regex("""(?:^|[\s{])$attribute\s*=\s*["']([^"']+)["']""")
    return pattern.find(grammar.readText())?.groupValues?.get(1)
  }

  private fun isPsiGenerationEnabled(grammar: File): Boolean {
    val content = grammar.readText()
    val explicitFlag = Regex(
      """(?:^|[\s{])generatePsi\s*=\s*(true|false)\b""",
      RegexOption.IGNORE_CASE
    ).find(content)?.groupValues?.get(1)?.toBooleanStrictOrNull()
    if (explicitFlag != null) return explicitFlag

    // Grammar-Kit also accepts generate=[psi="no"] in BNF attributes.
    val disabledPsi = Regex(
      """generate\s*=\s*\[[^]]*\bpsi\s*=\s*["']?no["']?""",
      RegexOption.IGNORE_CASE
    ).containsMatchIn(content)
    return !disabledPsi
  }

  /**
   * Sets a Grammar-Kit task property without linking this convention to the
   * plugin's implementation classes. File-backed Gradle properties are assigned
   * a File; scalar properties retain their native scalar type.
   */
  private fun Any.setTaskProperty(name: String, value: Any) {
    val getterName = "get" + name.replaceFirstChar(Char::uppercase)
    val getter = javaClass.methods.firstOrNull {
      it.name == getterName && it.parameterCount == 0
    } ?: throw GradleException(
      "Grammar-Kit task ${javaClass.name} does not expose property '$name'."
    )

    val property = getter.invoke(this)
    val setter = property.javaClass.methods.firstOrNull { method ->
      method.name == "set" &&
        method.parameterCount == 1 &&
        method.parameterTypes[0].isAssignableFrom(value.javaClass)
    } ?: throw GradleException(
      "Grammar-Kit property '$name' on ${javaClass.name} cannot accept ${value.javaClass.name}."
    )
    setter.invoke(property, value)
  }
}
