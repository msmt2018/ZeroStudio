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
  api(project(":editor-core:piecetable"))
  implementation(libs.common.kotlin.coroutines.android)

  testImplementation(libs.tests.junit)
  testImplementation(libs.common.kotlin.coroutines.android)
}
