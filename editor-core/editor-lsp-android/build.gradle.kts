import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.lsp.android"
}

dependencies {
  api(project(":editor-core:editor-lsp"))
}
