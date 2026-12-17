import com.zerostudio.idea.build.config.BuildConfig

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.editorcore"
  buildFeatures { compose = true }
  defaultConfig {
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
}

dependencies {
  api(project(":editor-core:editor-api"))
  api(project(":editor-core:editor-runtime"))
  api(project(":core:actions:compose"))
  implementation(project(":editor-core:editor-presentation"))
  implementation(project(":editor-core:editor-tools"))
  implementation(project(":editor-core:editor-language"))
  implementation(project(":editor-core:editor-lsp"))
  implementation(project(":editor-core:document-engine"))
  implementation(project(":editor-core:document-paging"))
  implementation(project(":editor-core:document-io"))
  api(project(":editor-core:sora-editor"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)

  androidTestImplementation(libs.tests.androidx.test.core)
  androidTestImplementation(libs.tests.androidx.test.runner)
  androidTestImplementation(libs.tests.androidx.junit)
}
