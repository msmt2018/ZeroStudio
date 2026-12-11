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
  implementation(project(":editor-core:sora-editor"))
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)

  testImplementation(libs.tests.junit)
}
