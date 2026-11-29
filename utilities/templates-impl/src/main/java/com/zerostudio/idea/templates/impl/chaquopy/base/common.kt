package com.zerostudio.idea.templates.impl.chaquopy.base

import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import java.io.File

private const val CHAQUOPY_VERSION = "17.0.0"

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
 * Adds Chaquopy to the generated app module after the normal module finalizer has
 * produced its Gradle file. Writing build.gradle during the recipe is too early:
 * commonPostRecipe() would overwrite it immediately afterwards.
 */
internal fun AndroidModuleTemplateBuilder.writeChaquopyTemplate(spec: ChaquopyTemplateSpec) {
  when (spec.uiKind) {
    ChaquopyUiKind.Xml -> Unit
    ChaquopyUiKind.Compose -> {
      isComposeModule = true
      addDependency("androidx.activity", "activity-compose", "1.10.1")
      addDependency("androidx.compose.material3", "material3", "1.3.2")
    }
    ChaquopyUiKind.Litho -> {
      addDependency("com.facebook.litho", "litho-core", "0.50.2")
      addDependency("com.facebook.litho", "litho-widget", "0.50.2")
      addDependency("com.facebook.soloader", "soloader", "0.10.5")
    }
  }

  val appGradleFile = buildGradleFile()
  postRecipe = commonPostRecipe {
    copyDefaultRes()

    var gradle = appGradleFile.readText()
    val chaquopyPlugin =
        if (data.useKts) {
          """id("com.chaquo.python") version "$CHAQUOPY_VERSION""""
        } else {
          """id 'com.chaquo.python' version '$CHAQUOPY_VERSION'"""
        }
    check(gradle.contains("plugins {")) {
      "Generated app Gradle file does not contain a plugins block: $appGradleFile"
    }
    gradle = gradle.replaceFirst("plugins {", "plugins {\n    $chaquopyPlugin")
    val chaquopyConfig =
        if (data.useKts) {
          """
          
          chaquopy {
            defaultConfig {
              pip {
                install("six")
              }
            }
          }
          """
        } else {
          """
          
          chaquopy {
            defaultConfig {
              pip {
                install "six"
              }
            }
          }
          """
        }
    save(gradle.trimEnd() + chaquopyConfig, appGradleFile)
  }

  val pythonDir = File(data.projectDir, "src/main/python")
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
