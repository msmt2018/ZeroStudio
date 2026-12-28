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
}

dependencies {
  // Compile and package the complete Editor Core implementation as an independent host.
  implementation(project(":editor-core:editor-api"))
  implementation(project(":editor-core:document-engine"))
  implementation(project(":editor-core:document-io"))
  implementation(project(":editor-core:document-paging"))
  implementation(project(":editor-core:editor-runtime"))
  implementation(project(":editor-core:editor-presentation"))
  implementation(project(":editor-core:editor-tools"))
  implementation(project(":editor-core:editor-language"))
  implementation(project(":editor-core:editor-lsp"))
  implementation(project(":editor-core:editor-lsp-android"))
  implementation(project(":editor-core:sora-editor"))
  implementation(project(":editor-core:editor-core"))

  // Editor App menu contributions reuse the shared Actions Core runtime and Compose host.
  implementation(project(":core:actions:core"))
  implementation(project(":core:actions:compose"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.bundles.compose)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
}
