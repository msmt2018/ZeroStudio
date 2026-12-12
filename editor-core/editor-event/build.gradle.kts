import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.editor.event"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(libs.kotlinx.coroutines.core)
  testImplementation(libs.tests.junit)
}
