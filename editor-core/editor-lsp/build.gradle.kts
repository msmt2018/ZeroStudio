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
  implementation(project(":editor-core:editor-lsp-model"))
  implementation(project(":editor-core:editor-lsp-client"))
}
