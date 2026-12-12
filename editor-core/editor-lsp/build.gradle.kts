import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.lsp"
}

dependencies {
  api(project(":editor-core:editor-api"))
  api(libs.common.org.eclipse.lsp4j)
  implementation(libs.common.lsp4j.jsonrpc)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
  testImplementation(libs.common.kotlin.coroutines.android)
}
