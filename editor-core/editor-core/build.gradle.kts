import com.zerostudio.idea.build.config.BuildConfig

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.org.jetbrains.kotlin.plugin.compose)
}

android {
  namespace = "${BuildConfig.packageName}.editorcore"
  buildFeatures { compose = true }
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:editor-runtime"))
  implementation(project(":editor-core:editor-presentation"))
  implementation(project(":editor-core:editor-tools"))
  implementation(project(":editor-core:editor-language"))
  implementation(project(":editor-core:editor-lsp"))
  implementation(project(":editor-core:document-engine"))
  implementation(project(":editor-core:document-paging"))
  implementation(project(":editor-core:document-io"))
  implementation(project(":editor-core:sora-editor"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)

  testImplementation(libs.tests.junit)
}
