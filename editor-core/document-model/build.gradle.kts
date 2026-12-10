import com.zerostudio.idea.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.editorcore.document.model"
}

dependencies {
  api(project(":editor-core:editor-api"))
  implementation(project(":editor-core:document-storage"))

  testImplementation(libs.tests.junit)
  testImplementation(libs.common.kotlin.coroutines.android)
}
