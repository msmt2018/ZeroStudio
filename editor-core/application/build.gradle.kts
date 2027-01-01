import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.application")
  id("kotlin-android")
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.app"

  defaultConfig {
    applicationId = "${BuildConfig.packageName}.editorcore.app"
    versionCode = 1
    versionName = "1.0"
  }

  buildFeatures {
    compose = true
  }

  testOptions {
    unitTests.isIncludeAndroidResources = true
  }
}

dependencies {
  implementation(project(":editor-core:api"))

  // Editor App menu contributions reuse the shared Actions Core runtime and Compose host.
  implementation(project(":core:actions:core"))
  implementation(project(":core:actions:compose"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.bundles.compose)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.common.kotlin.coroutines.android)
  implementation(libs.androidx.lifecycle.runtime.ktx)

  testImplementation(libs.tests.junit)
  testImplementation(libs.tests.robolectric)
}