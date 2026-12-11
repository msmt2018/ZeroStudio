import com.zerostudio.idea.build.config.BuildConfig

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.compose"

  buildFeatures {
    compose = true
  }
}

dependencies {
  api(project(":editor-core:editor-api"))
  api(platform(libs.androidx.compose.bom))
  api(libs.androidx.compose.foundation)
  api(libs.androidx.compose.material3)
  api(libs.androidx.compose.ui)
  api(libs.androidx.compose.ui.graphics)

  testImplementation(libs.tests.junit)
}
