import com.zerostudio.idea.build.config.BuildConfig

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.editorcore"

  buildFeatures {
    compose = true
  }
}

dependencies {
  api(project(":editor-core:editor-api"))
  api(project(":editor-core:editor-compose"))
}
