import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.presentation"

  buildFeatures {
    compose = true
  }

  defaultConfig {
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:document-paging"))
  implementation(libs.kotlinx.coroutines.core)

  // Compose UI is the rendering backend; this module deliberately does not own
  // an Activity, View hierarchy, or lifecycle integration.
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.foundation)

  testImplementation(libs.tests.junit)

  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.tests.androidx.test.runner)
  androidTestImplementation(libs.tests.androidx.junit)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
