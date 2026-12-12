import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.model"
}

dependencies {
  api(project(":editor-core:editor-api"))
  testImplementation(libs.tests.junit)
}
