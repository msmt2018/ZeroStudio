package com.zerostudio.idea.templates.impl.template.library.baselineProfile

import com.zerostudio.idea.templates.ProjectTemplateData
import com.zerostudio.idea.templates.base.AndroidModuleTemplateBuilder

internal fun AndroidModuleTemplateBuilder.baselineProfileKtDsl(
    projectData: ProjectTemplateData,
): String {
  val namespace = data.packageName
  val compileSdk = data.versions.compileSdk.api
  val pluginsBlock =
      if (data.useToml) {
        """
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.baselineprofile)
}
"""
      } else {
        """
plugins {
    id("com.android.test") version "\${projectData.version.gradlePlugin}"
    id("org.jetbrains.kotlin.android") version "\${projectData.version.kotlin}"
    id("androidx.baselineprofile") version "1.2.4"
}
"""
      }
  val dependenciesBlock =
      if (data.useToml) {
        """
dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.junit)
    implementation(libs.androidx.espresso.core)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.profileinstaller)
}
"""
      } else {
        """
dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.2.4")
    implementation("androidx.test.ext:junit:1.1.5")
    implementation("androidx.test.espresso:espresso-core:3.5.1")
    implementation("androidx.test.uiautomator:uiautomator:2.2.0")
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
}
"""
      }
  return """
\$pluginsBlock

android {
    namespace = "\$namespace"
    compileSdk = \$compileSdk
    targetProjectPath = ":app"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        managedDevices {
            // 在此列出要在 CI 上运行的设备
        }
    }
}

baselineProfile {
    managedBenchmarkRules = listOf(
        "\$namespace.BaselineProfileGenerator",
        "\$namespace.StartupBenchmarks",
    )
}

\$dependenciesBlock
"""
      .trimIndent()
}
