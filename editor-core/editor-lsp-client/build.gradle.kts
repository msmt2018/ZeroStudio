import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.lsp.client"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:editor-lsp-model"))
  implementation(libs.common.org.eclipse.lsp4j)
  implementation(libs.common.lsp4j.jsonrpc)
}

dependencies {
  testImplementation(libs.tests.junit)
}
