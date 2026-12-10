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

package com.zerostudio.idea.templates

import com.google.common.truth.Truth.assertThat
import com.zerostudio.idea.templates.Language.Java
import com.zerostudio.idea.templates.Language.Kotlin
import com.zerostudio.idea.templates.impl.chaquopy.compose.chaquopyComposeDemoProject
import com.zerostudio.idea.templates.impl.chaquopy.litho.chaquopyLithoDemoProject
import com.zerostudio.idea.templates.impl.chaquopy.xml.chaquopyXmlDemoProject
import com.zerostudio.idea.templates.impl.lithoClassic.lithoClassicProject
import com.zerostudio.idea.templates.impl.lithoCompose.lithoComposeProject
import com.zerostudio.idea.templates.impl.nativeTemplate.imguiActivityProject.imguiActivityProject
import com.zerostudio.idea.templates.impl.template.library.baselineProfile.baselineProfileLibraryProject
import com.zerostudio.idea.utils.Environment
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TemplateGenerationRegressionTest {

  @Test
  fun `Chaquopy XML template generates Kotlin and Java projects`() {
    val name = "ChaquopyXmlRegression"
    testTemplate(name, languages = arrayOf(Kotlin, Java)) { chaquopyXmlDemoProject() }

    assertChaquopyProject(name, Kotlin, useKts = false)
    assertChaquopyProject(name, Kotlin, useKts = true)
    assertChaquopyProject(name, Java, useKts = false)
    assertChaquopyProject(name, Java, useKts = true)

    for (language in arrayOf(Kotlin, Java)) {
      for (useKts in listOf(false, true)) {
        val project = generatedProject(name, language, useKts)
        assertThat(File(project, "app/src/main/res/layout/activity_main.xml").isFile).isTrue()
      }
    }
  }

  @Test
  fun `Chaquopy XML template supports both DSLs without a version catalog`() {
    mockPrefManager()
    Environment.PROJECTS_DIR = testProjectsDir

    for (useKts in listOf(false, true)) {
      val suffix = if (useKts) "WithKts" else "WithoutKts"
      val projectName = "ChaquopyNoTomlRegressionGradleProjectKotlin$suffix"
      File(testProjectsDir, projectName).apply { if (exists()) deleteRecursively() }

      val template = chaquopyXmlDemoProject()
      mockTemplateDatas(useKts)
      try {
        template.setupRootProjectParams(
            name = projectName,
            packageName = "com.zerostudio.idea.template.kotlin" + if (useKts) ".kts" else "",
            language = Kotlin,
        )
        (template.parameters.toList()[5] as BooleanParameter).setValue(useKts)
        (template.parameters.toList()[6] as BooleanParameter).setValue(false)
        template.executeRecipe()
      } finally {
        unmockTemplateDatas()
      }

      assertChaquopyProject("ChaquopyNoTomlRegression", Kotlin, useKts, useToml = false)
      assertThat(File(File(testProjectsDir, projectName), "gradle/libs.versions.toml").exists()).isFalse()
    }
  }

  @Test
  fun `Chaquopy Compose template generates a runnable Kotlin project`() {
    val name = "ChaquopyComposeRegression"
    testTemplate(name, languages = arrayOf(Kotlin)) { chaquopyComposeDemoProject() }

    assertChaquopyProject(name, Kotlin, useKts = false)
    assertChaquopyProject(name, Kotlin, useKts = true)

    val project = generatedProject(name, Kotlin, useKts = true)
    val activity = generatedActivity(project, Kotlin, useKts = true).readText()
    assertThat(activity).contains("setContent")
    assertThat(activity).contains("Python.getInstance()")
  }

  @Test
  fun `Chaquopy Litho template generates Kotlin and Java projects`() {
    val name = "ChaquopyLithoRegression"
    testTemplate(name, languages = arrayOf(Kotlin, Java)) { chaquopyLithoDemoProject() }

    for (language in arrayOf(Kotlin, Java)) {
      for (useKts in listOf(false, true)) {
        assertChaquopyProject(name, language, useKts)
        val activity = generatedActivity(generatedProject(name, language, useKts), language, useKts).readText()
        assertThat(activity).contains("Python.getInstance()")
        assertThat(activity).contains("LithoView")
        assertThat(activity).contains("SoLoader.init")
      }
    }
  }

  @Test
  fun `Litho Classic template generates its application and activity sources`() {
    val name = "LithoClassicRegression"
    testTemplate(name, languages = arrayOf(Kotlin, Java)) { lithoClassicProject() }

    for (language in arrayOf(Kotlin, Java)) {
      for (useKts in listOf(false, true)) {
        val project = generatedProject(name, language, useKts)
        val activity = generatedActivity(project, language, useKts).readText()
        val application = generatedSource(project, language, useKts, "MyApplication").readText()
        val manifest = File(project, "app/src/main/AndroidManifest.xml").readText()
        val build = generatedBuildText(project, useKts) + generatedModuleBuildText(project, "app", useKts)

        assertThat(activity).contains("LithoView")
        assertThat(application).contains("SoLoader.init")
        assertThat(manifest).contains(".MyApplication")
        assertThat(File(project, "app/src/main/res/layout/activity_main.xml").isFile).isTrue()
        assertThat(File(project, "app/src/main/res/values/themes.xml").isFile).isTrue()
        assertThat(build).contains("com.facebook.litho")
        assertThat(build).contains("0.50.2")
      }
    }
  }

  @Test
  fun `Litho Compose template generates its Compose host and Litho view`() {
    val name = "LithoComposeRegression"
    testTemplate(name, languages = arrayOf(Kotlin)) { lithoComposeProject() }

    for (useKts in listOf(false, true)) {
      val project = generatedProject(name, Kotlin, useKts)
      val activity = generatedActivity(project, Kotlin, useKts).readText()
      val build = generatedBuildText(project, useKts) + generatedModuleBuildText(project, "app", useKts)

      assertThat(activity).contains("AndroidView")
      assertThat(activity).contains("LithoView")
      assertThat(activity).contains("SoLoader.init")
      assertThat(build).contains("com.facebook.litho")
      assertThat(build).contains("0.50.2")
      assertThat(build).contains("com.google.android.material")
      assertThat(File(project, "app/src/main/res/values/themes.xml").isFile).isTrue()
    }
  }

  @Test
  fun `ImGui template extracts the Android make file into the NDK build directory`() {
    val name = "ImguiStructureRegression"
    testTemplate(name, languages = arrayOf(Kotlin)) { imguiActivityProject() }

    for (useKts in listOf(false, true)) {
      val project = generatedProject(name, Kotlin, useKts)
      val androidMk = File(project, "app/src/main/jni/Android.mk")
      val manifest = File(project, "app/src/main/AndroidManifest.xml").readText()
      val build = generatedModuleBuildText(project, "app", useKts)
      assertThat(androidMk.isFile).isTrue()
      val moduleName =
          Regex("""(?m)^\s*LOCAL_MODULE\s*:?=\s*([A-Za-z0-9_]+)""")
              .find(androidMk.readText())
              ?.groupValues
              ?.get(1)

      assertThat(moduleName).isNotNull()
      assertThat(manifest).contains("android.app.lib_name")
      assertThat(manifest).contains("android:value=\"$moduleName\"")
      assertThat(build).contains("ndkBuild")
      assertThat(build).contains("Android.mk")
      assertThat(generatedActivity(project, Kotlin, useKts).isFile).isTrue()
    }
  }

  @Test
  fun `Baseline Profile template generates the app and test module structure`() {
    val name = "BaselineProfileRegression"
    testTemplate(name, languages = arrayOf(Kotlin, Java)) { baselineProfileLibraryProject() }

    for (language in arrayOf(Kotlin, Java)) {
      for (useKts in listOf(false, true)) {
        val project = generatedProject(name, language, useKts)
        val appBuild = generatedModuleBuildText(project, "app", useKts)
        val profileBuild = generatedModuleBuildText(project, "baselineprofile", useKts)
        val build = generatedBuildText(project, useKts) + appBuild + profileBuild
        val profilePackage = packagePath(language, useKts) + "/baselineprofile"
        val generator = File(
            project,
            "baselineprofile/src/main/java/$profilePackage/BaselineProfileGenerator.kt",
        )
        val benchmarks = File(
            project,
            "baselineprofile/src/main/java/$profilePackage/StartupBenchmarks.kt",
        )

        assertThat(File(project, "app/src/main/AndroidManifest.xml").isFile).isTrue()
        assertThat(generatedActivity(project, language, useKts).isFile).isTrue()
        assertThat(File(project, "baselineprofile/src/main/AndroidManifest.xml").isFile).isTrue()
        assertThat(generator.isFile).isTrue()
        assertThat(benchmarks.isFile).isTrue()
        assertThat(generator.readText()).contains("startActivityAndWait()")
        assertThat(benchmarks.readText()).contains("BaselineProfileMode.Require")
        assertThat(appBuild).contains("baselineProfile")
        assertThat(profileBuild).contains("targetProjectPath")
        assertThat(build).contains("com.android.test")
        assertThat(build).contains("androidx.baselineprofile")
        assertThat(build).contains("1.5.0")
        assertThat(build).contains("benchmark-macro-junit4")
        assertThat(build).contains("1.3.0")
        assertThat(build).contains("3.7.0")
        assertThat(build).contains("2.3.0")
        assertThat(build).contains("profileinstaller")
        assertThat(build).contains("1.4.1")
      }
    }
  }

  private fun assertChaquopyProject(
      name: String,
      language: Language,
      useKts: Boolean,
      useToml: Boolean = true,
  ) {
    val project = generatedProject(name, language, useKts)
    val appBuild = generatedModuleBuildText(project, "app", useKts)
    val rootAndCatalog = generatedBuildText(project, useKts)
    val python = File(project, "app/src/main/python/main.py")
    val activity = generatedActivity(project, language, useKts)
    val catalog = File(project, "gradle/libs.versions.toml")

    assertThat(catalog.isFile).isEqualTo(useToml)
    assertThat(activity.isFile).isTrue()
    assertThat(activity.readText()).contains("Python.start")
    assertThat(activity.readText()).contains("Python.getInstance()")
    assertThat(activity.readText()).contains("callAttr")
    assertThat(python.isFile).isTrue()
    assertThat(python.readText()).contains("def get_message")
    assertThat(appBuild).contains("com.chaquo.python")
    assertThat(appBuild).contains("abiFilters")
    assertThat(appBuild).contains("arm64-v8a")
    assertThat(appBuild).contains("x86_64")
    assertThat(appBuild).contains("version = \"3.13\"")
    assertThat(
        Regex("""(?m)^[ \t]*minSdk[ \t]*=?[ \t]*24[ \t]*$""")
            .containsMatchIn(appBuild)
    ).isTrue()
    assertThat(rootAndCatalog).contains("com.chaquo.python")
    assertThat(rootAndCatalog).contains("17.2.0")
  }

  private fun generatedProject(name: String, language: Language, useKts: Boolean): File {
    val suffix = if (useKts) "WithKts" else "WithoutKts"
    return File(testProjectsDir, "${name}GradleProject${language.name}$suffix")
  }

  private fun packagePath(language: Language, useKts: Boolean): String {
    val packageName = "com.zerostudio.idea.template.${language.lang}" + if (useKts) ".kts" else ""
    return packageName.replace('.', '/')
  }

  private fun generatedActivity(project: File, language: Language, useKts: Boolean): File {
    val extension = if (language == Kotlin) "kt" else "java"
    return File(project, "app/src/main/java/${packagePath(language, useKts)}/MainActivity.$extension")
  }

  private fun generatedSource(
      project: File,
      language: Language,
      useKts: Boolean,
      className: String,
  ): File {
    val extension = if (language == Kotlin) "kt" else "java"
    return File(project, "app/src/main/java/${packagePath(language, useKts)}/$className.$extension")
  }

  private fun generatedModuleBuildText(project: File, module: String, useKts: Boolean): String {
    val extension = if (useKts) ".gradle.kts" else ".gradle"
    return File(project, "$module/build$extension").readText()
  }

  private fun generatedBuildText(project: File, useKts: Boolean): String {
    val extension = if (useKts) ".gradle.kts" else ".gradle"
    val rootBuild = File(project, "build$extension").readText()
    val catalog = File(project, "gradle/libs.versions.toml")
    return rootBuild + if (catalog.isFile) catalog.readText() else ""
  }
}
