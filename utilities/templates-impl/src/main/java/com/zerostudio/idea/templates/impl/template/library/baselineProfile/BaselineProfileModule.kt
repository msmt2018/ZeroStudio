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
private const val BENCHMARK_MACRO_JUNIT4_VERSION = "1.2.4"
private const val ANDROIDX_JUNIT_VERSION = "1.1.5"
private const val ESPRESSO_CORE_VERSION = "3.5.1"
private const val UIAUTOMATOR_VERSION = "2.2.0"
private const val PROFILEINSTALLER_VERSION = "1.3.1"

/**
 * Adds a `:baselineprofile` library module to the project.
 *
 * Behaviour:
 *  - Marks the project as having a baseline profile module, which causes
 *    [com.zerostudio.idea.templates.base.ProjectTemplateBuilder.generateToml]
 *    to also emit the `android-test` and `baselineprofile` plugin aliases.
 *  - Registers the benchmark-related dependencies so they show up in
 *    `gradle/libs.versions.toml`.
 *  - Writes an empty `AndroidManifest.xml` (only `<manifest />`) and the
 *    module-specific `build.gradle[.kts]` source code.
 *  - Generates `BaselineProfileGenerator` and `StartupBenchmarks` source files
 *    under `src/main/java`.
 */
internal inline fun ProjectTemplateBuilder.addBaselineProfileModule(
    name: String = ":baselineprofile",
    crossinline block: AndroidModuleTemplateBuilder.() -> Unit = {},
) {
  // 提前收集项目级参数，用于模块数据
  val projectData = data
  val moduleData =
      ModuleTemplateData(
          name = name,
          appName = null,
          // baselineprofile 模块的 namespace 与 app 共享一个 packageName（保持一致，便于生成器中引用）
          packageName = "${projectData.packageName}.baselineprofile",
          projectDir = projectData.moduleNameToDir(name),
          type = ModuleType.AndroidLibrary,
          language = Language.Kotlin,
          useKts = projectData.useKts,
          useToml = projectData.useToml,
          minSdk = Sdk.Lollipop,
          // 与 project 一致：
          ndkVersion = projectData.ndkVersion,
          cmakeVersion = projectData.cmakeVersion,
      )

  androidLibraryModule(
      name = name,
      moduleData = moduleData,
  ) {
    // 标记此模块为 baseline profile 模块 -> 自动通知项目模板需要 baselineprofile 相关插件
    isBaselineProfileModule = true

    // 自定义 postRecipe：写入空 manifest、build.gradle[.kts] 以及源代码
    postRecipe = {
      // .gitignore
      gitignore()

      // 1) 写入空 AndroidManifest.xml（只有 <manifest />）
      executor.save(
          """<?xml version="1.0" encoding="utf-8"?>
<manifest />
""",
          manifestFile(),
      )

      // 2) 写入模块级 build.gradle[.kts]
      executor.save(
          if (data.useKts) baselineProfileKtDsl(projectData) else baselineProfileGroovyDsl(projectData),
          buildGradleFile(),
      )

      // 3) 生成源代码：BaselineProfileGenerator / StartupBenchmarks
      sources {
        writeKtSrc(
            data.packageName,
            "BaselineProfileGenerator",
            source = { baselineProfileGeneratorSrc(projectData.packageName) },
        )
        writeKtSrc(
            data.packageName,
            "StartupBenchmarks",
            source = { startupBenchmarksSrc(projectData.packageName) },
        )
      }
    }

    // —— 依赖注册 ——
    // 使用 parseDependency 让 DSL/toml 自动按别名写入 libs.versions.toml
    // versionRefName 与已有 toml 的 [versions] 段命名保持一致，避免生成新的别名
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
    addDependency(
        parseDependency(
            "androidx.profileinstaller:profileinstaller:$PROFILEINSTALLER_VERSION",
            tomlAlias = "androidx-profileinstaller",
            versionRefName = "profileinstaller",
        ),
    )

    block()
  }
}
