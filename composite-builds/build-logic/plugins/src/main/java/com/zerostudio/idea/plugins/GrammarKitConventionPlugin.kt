package com.zerostudio.idea.plugins

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.intellij.platform.gradle.tasks.GenerateLexerTask
import org.jetbrains.intellij.platform.gradle.tasks.GenerateParserTask

/**
 * Generates language lexer/parser sources from editor-core/flex/<language>.
 *
 * Each language directory may contain one or more JFlex .flex files and
 * Grammar-Kit .bnf files. Generated output stays under build/generated and
 * is registered as a main source directory, so Java/Kotlin compilation
 * automatically depends on the corresponding generator tasks.
 *
 * Grammar files own their generated package declarations. This keeps output
 * isolated by language without writing generated files into tracked sources.
 */
class GrammarKitConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    target.pluginManager.apply("org.jetbrains.intellij.platform.grammarkit")

    val grammarRoot = target.rootProject.file("editor-core/flex")
    if (!grammarRoot.isDirectory) {
      target.logger.lifecycle(
        "Grammar-Kit: no editor-core/flex directory yet; generator tasks will be registered when language grammars are added."
      )
      return
    }

    val generatedSources = mutableListOf<TaskProvider<out Task>>()
    val languageDirectories =
      grammarRoot.listFiles()
        ?.filter { it.isDirectory }
        ?.sortedBy { it.name }
        .orEmpty()

    languageDirectories.forEach { languageDirectory ->
      val language = languageDirectory.name
      val languageTaskPart =
        language.split(Regex("[^A-Za-z0-9]+"))
          .filter(String::isNotBlank)
          .joinToString("") { part -> part.replaceFirstChar(Char::uppercase) }

      languageDirectory.listFiles()
        ?.filter { it.isFile && it.extension.equals("flex", ignoreCase = true) }
        ?.sortedBy { it.name }
        .orEmpty()
        .forEach { grammarFile ->
          val suffix = grammarFile.nameWithoutExtension
            .split(Regex("[^A-Za-z0-9]+"))
            .filter(String::isNotBlank)
            .joinToString("") { part -> part.replaceFirstChar(Char::uppercase) }
          val task = target.tasks.register(
            "generate${languageTaskPart}${suffix}Lexer",
            GenerateLexerTask::class.java,
          ) {
            sourceFile.set(grammarFile)
          }
          generatedSources += task
        }

      languageDirectory.listFiles()
        ?.filter { it.isFile && it.extension.equals("bnf", ignoreCase = true) }
        ?.sortedBy { it.name }
        .orEmpty()
        .forEach { grammarFile ->
          val suffix = grammarFile.nameWithoutExtension
            .split(Regex("[^A-Za-z0-9]+"))
            .filter(String::isNotBlank)
            .joinToString("") { part -> part.replaceFirstChar(Char::uppercase) }
          val task = target.tasks.register(
            "generate${languageTaskPart}${suffix}Parser",
            GenerateParserTask::class.java,
          ) {
            sourceFile.set(grammarFile)
          }
          generatedSources += task
        }
    }

    if (generatedSources.isEmpty()) {
      target.logger.lifecycle(
        "Grammar-Kit: no .flex or .bnf files found under ${grammarRoot.relativeTo(target.rootProject.projectDir)}."
      )
      return
    }

    target.plugins.withId("com.android.library") {
      val android = target.extensions.getByType(LibraryExtension::class.java)
      generatedSources.forEach { task ->
        android.sourceSets.getByName("main").java.srcDir(task)
      }
    }

    target.logger.lifecycle(
      "Grammar-Kit: registered ${generatedSources.size} lexer/parser generation task(s) from ${grammarRoot.relativeTo(target.rootProject.projectDir)}."
    )
  }
}
