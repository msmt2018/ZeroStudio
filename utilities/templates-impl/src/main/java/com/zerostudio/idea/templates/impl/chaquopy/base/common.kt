package com.zerostudio.idea.templates.impl.chaquopy.base

import com.zerostudio.idea.templates.SrcSet
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.composeDependencies
import java.io.File

enum class ChaquopyUiKind {
  Xml,
  Compose,
  Litho,
}

data class ChaquopyTemplateSpec(
    val uiKind: ChaquopyUiKind,
    val pythonModuleName: String,
    val pythonMessageArgument: String,
)

/**
 * Adds Chaquopy after the regular app-module Gradle script has been generated.
 * Saving app/build.gradle inside the recipe is incorrect because commonPostRecipe
 * subsequently replaces that file.
 */
internal fun AndroidModuleTemplateBuilder.writeChaquopyTemplate(spec: ChaquopyTemplateSpec) {
  projectBuilder?.enableChaquopySupport()
  when (spec.uiKind) {
    ChaquopyUiKind.Xml -> Unit
    ChaquopyUiKind.Compose -> {
      isComposeModule = true
      composeDependencies()
    }
    ChaquopyUiKind.Litho -> {
      addDependency("com.facebook.litho", "litho-core", "0.50.2")
      addDependency("com.facebook.litho", "litho-widget", "0.50.2")
      addDependency("com.facebook.soloader", "soloader", "0.10.5")
    }
  }

  val appGradleFile = buildGradleFile()
  val useKts = data.useKts
  postRecipe = commonPostRecipe {
    copyDefaultRes()

    val gradle = appGradleFile.readText()
    val pluginLine =
        if (useKts) {
          "id(\"com.chaquo.python\")"
        } else {
          "id 'com.chaquo.python'"
        }
    check(gradle.contains("plugins {")) {
      "Generated app Gradle file does not contain a plugins block: $appGradleFile"
    }
    var updatedGradle = gradle.replaceFirst("plugins {", "plugins {\n    $pluginLine")

    val minSdkPattern = Regex("""(?m)^([ \t]*)minSdk([ \t]*=[ \t]*|[ \t]+)(\d+)""")
    val minSdkMatch = minSdkPattern.find(updatedGradle)
        ?: error("Generated app Gradle file has no minSdk declaration")
    if (minSdkMatch.groupValues[3].toInt() < 24) {
      updatedGradle = updatedGradle.replaceRange(
          minSdkMatch.range,
          minSdkMatch.groupValues[1] + "minSdk" + minSdkMatch.groupValues[2] + "24",
      )
    }

    val abiBlock = if (useKts) {
      """ndk { abiFilters += listOf("arm64-v8a", "x86_64") }"""
    } else {
      """ndk { abiFilters "arm64-v8a", "x86_64" }"""
    }
    val defaultConfigMatch = Regex("""(?m)^([ \t]*)defaultConfig[ \t]*\{""").find(updatedGradle)
        ?: error("Generated app Gradle file has no defaultConfig block")
    val insertAt = defaultConfigMatch.range.last + 1
    updatedGradle = updatedGradle.substring(0, insertAt) + "\n        " + abiBlock + updatedGradle.substring(insertAt)
    val chaquopyConfig =
        if (useKts) {
          """
          
          chaquopy {
            defaultConfig {
              version = "3.13"
            }
          }
          """
        } else {
          """
          
          chaquopy {
            defaultConfig {
              version = "3.13"
            }
          }
          """
        }
    save(updatedGradle.trimEnd() + chaquopyConfig, appGradleFile)
  }

  // Resolve from the module source-set root rather than projectDir: projectDir can
  // refer to the generated project root in templates using the default module data.
  val pythonDir = File(srcFolder(SrcSet.Main), "python")
  executor.save(
      pythonModule(spec.pythonMessageArgument),
      File(pythonDir, "${spec.pythonModuleName}.py"),
  )
}

private fun pythonModule(messageTarget: String) =
    """def get_message(name=None):
    target = name or "$messageTarget"
    return f"Hello from Chaquopy, {target}!"
"""
        .trim()
