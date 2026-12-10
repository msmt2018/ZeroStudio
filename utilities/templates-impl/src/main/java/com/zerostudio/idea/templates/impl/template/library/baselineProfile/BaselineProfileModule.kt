package com.zerostudio.idea.templates.impl.template.library.baselineProfile

import com.zerostudio.idea.templates.Language
import com.zerostudio.idea.templates.ModuleTemplateData
import com.zerostudio.idea.templates.ModuleType
import com.zerostudio.idea.templates.Sdk
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder
import com.zerostudio.idea.templates.base.ProjectTemplateBuilder
import com.zerostudio.idea.templates.base.models.parseDependency
import com.zerostudio.idea.templates.base.modules.android.androidLibraryModule
import com.zerostudio.idea.templates.base.util.moduleNameToDir

/**
 * Version catalog values used by the baseline profile module. Centralised so the
 * generated `libs.versions.toml` and module-level `build.gradle` always agree.
 *
 * The `baselineprofile` plugin version itself is written by
 * [com.zerostudio.idea.templates.base.ProjectTemplateBuilder.generateToml].
 */
private const val BENCHMARK_MACRO_JUNIT4_VERSION = "1.5.0"
private const val ANDROIDX_JUNIT_VERSION = "1.3.0"
private const val ESPRESSO_CORE_VERSION = "3.7.0"
private const val UIAUTOMATOR_VERSION = "2.3.0"
private const val PROFILEINSTALLER_VERSION = "1.4.1"

/**
 * Adds a `:baselineprofile` module.
 *
 * Project and default-module data are intentionally resolved by the deferred provider:
 * template builders are configured before `setupRootProjectParams` initializes those values.
 */
internal inline fun ProjectTemplateBuilder.addBaselineProfileModule(
    name: String = ":baselineprofile",
    crossinline block: AndroidModuleTemplateBuilder.() -> Unit = {},
) {
  val projectBuilder = this

  androidLibraryModule(
      name = name,
      moduleDataProvider = {
        val projectData = projectBuilder.data
        val appPackageName = projectBuilder.defaultModuleData.packageName
        ModuleTemplateData(
            name = name,
            appName = null,
            packageName = "$appPackageName.baselineprofile",
            projectDir = projectData.moduleNameToDir(name),
            type = ModuleType.AndroidLibrary,
            language = Language.Kotlin,
            useKts = projectData.useKts,
            useToml = projectData.useToml,
            minSdk = Sdk.Lollipop,
            ndkVersion = projectData.ndkVersion,
            cmakeVersion = projectData.cmakeVersion,
        )
      },
  ) {
    isBaselineProfileModule = true

    postRecipe = {
      val projectData = projectBuilder.data
      val appPackageName = projectBuilder.defaultModuleData.packageName

      gitignore()
      executor.save(
          """<?xml version="1.0" encoding="utf-8"?>
<manifest />
""",
          manifestFile(),
      )
      executor.save(
          if (data.useKts) baselineProfileKtDsl(projectData)
          else baselineProfileGroovyDsl(projectData),
          buildGradleFile(),
      )
      sources {
        writeKtSrc(
            data.packageName,
            "BaselineProfileGenerator",
            source = { baselineProfileGeneratorSrc(appPackageName) },
        )
        writeKtSrc(
            data.packageName,
            "StartupBenchmarks",
            source = { startupBenchmarksSrc(appPackageName) },
        )
      }
    }

    addDependency(
        parseDependency(
            "androidx.benchmark:benchmark-macro-junit4:$BENCHMARK_MACRO_JUNIT4_VERSION",
            tomlAlias = "androidx-benchmark-macro-junit4",
            versionRefName = "benchmarkMacroJunit4",
        ),
    )
    addDependency(
        parseDependency(
            "androidx.test.ext:junit:$ANDROIDX_JUNIT_VERSION",
            tomlAlias = "androidx-junit",
            versionRefName = "junitVersion",
        ),
    )
    addDependency(
        parseDependency(
            "androidx.test.espresso:espresso-core:$ESPRESSO_CORE_VERSION",
            tomlAlias = "androidx-espresso-core",
            versionRefName = "espressoCore",
        ),
    )
    addDependency(
        parseDependency(
            "androidx.test.uiautomator:uiautomator:$UIAUTOMATOR_VERSION",
            tomlAlias = "androidx-uiautomator",
            versionRefName = "uiautomator",
        ),
    )
    block()
  }
}
